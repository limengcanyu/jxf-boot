package org.asura.redis.reactive.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.lang.reflect.Method;
import java.net.URI;
import java.util.List;
import io.lettuce.core.RedisCommandExecutionException;
import org.asura.redis.reactive.exception.SessionNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.TypeMismatchException;
import org.springframework.core.MethodParameter;
import org.springframework.data.redis.serializer.SerializationException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.reactive.resource.NoResourceFoundException;
import org.springframework.web.server.MethodNotAllowedException;
import org.springframework.web.server.NotAcceptableStatusException;
import org.springframework.web.server.ServerWebInputException;
import org.springframework.web.server.UnsupportedMediaTypeStatusException;

/**
 * 异常处理器与 DTO 映射的单测。
 *
 * <p>异常处理器用的是 RFC 7807 的 `ProblemDetail`：状态码在 `status`、错误码在自定义属性 `code`。
 * 调用方（前端或网关）实际依赖的是 `code`，不是文案，所以这里断言的是 `code` 而不是中文标题。
 *
 * <p>框架 4xx 的用例（404/405/415/406/参数类型错）是这一轮补的：这些异常以前不接，
 * 会落到 Boot 默认的 {@code {timestamp,path,status,error}}，形状和业务错误不一致，
 * {@code error} 还是英文。</p>
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("会话不存在 → 404 + SESSION_NOT_FOUND，detail 里带 userId")
    void mapsSessionNotFoundTo404() {
        ProblemDetail detail = handler.onSessionNotFound(new SessionNotFoundException("u404"));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(detail.getProperties()).containsEntry("code", "SESSION_NOT_FOUND");
        assertThat(detail.getDetail()).contains("u404");
        assertThat(detail.getTitle()).isEqualTo("会话不存在");
    }

    @Test
    @DisplayName("参数不合法 → 400 + INVALID_ARGUMENT，原因原样带上")
    void mapsIllegalArgumentTo400() {
        ProblemDetail detail = handler.onInvalidArgument(new IllegalArgumentException("ranking-size 必须为正数"));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(detail.getProperties()).containsEntry("code", "INVALID_ARGUMENT");
        // title 是客户端提示条的正文，删掉 setTitle 只会退成 "Bad Request"
        assertThat(detail.getTitle()).isEqualTo("请求参数不合法");
        assertThat(detail.getDetail()).contains("ranking-size");
    }

    @Test
    @DisplayName("Redis 值读不出来 → 500 + DATA_UNREADABLE，不能混成 400 让人去改请求参数")
    void mapsUnreadableValueTo500WithCode() {
        ProblemDetail detail = handler.onUnreadableRedisValue(
                new SerializationException("Could not read JSON", new IllegalStateException("bad token")));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(detail.getProperties()).containsEntry("code", "DATA_UNREADABLE");
        assertThat(detail.getTitle()).isEqualTo("数据无法解析");
        assertThat(detail.getDetail()).contains("bad token");
    }

    @Test
    @DisplayName("WRONGTYPE 这类 Redis 拒绝 → 500 + DATA_UNREADABLE，不落 WebFlux 默认错误体")
    void mapsRedisCommandRejectedTo500WithCode() {
        // 改前实测这条路径回的是 {"timestamp","path","status":500,"error":"Internal Server Error",
        // "trace":"…整条堆栈…","message":"WRONGTYPE Operation against a key holding the wrong kind of value"}
        ProblemDetail detail = handler.onRedisCommandRejected(
                new RedisCommandExecutionException("WRONGTYPE Operation against a key holding the wrong kind of value"));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(detail.getProperties()).containsEntry("code", "DATA_UNREADABLE");
        assertThat(detail.getTitle()).isEqualTo("数据无法解析");
        assertThat(detail.getDetail()).contains("人工确认后清理该 key", "WRONGTYPE");
    }

    @Test
    @DisplayName("未预期异常 → 500 + INTERNAL_ERROR，固定文案，不把原始消息回给调用方")
    void mapsUnexpectedTo500WithoutLeakingMessage() {
        ProblemDetail detail = handler.onUnexpected(
                new IllegalStateException("redis://10.0.0.9:6380 password=secret"));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(detail.getProperties()).containsEntry("code", "INTERNAL_ERROR");
        assertThat(detail.getTitle()).isEqualTo("服务内部错误");
        assertThat(detail.getDetail()).isEqualTo("服务内部错误，请稍后重试");
        assertThat(detail.getDetail()).doesNotContain("10.0.0.9", "secret");
    }

    @Test
    @DisplayName("路径不存在 → 404 + NOT_FOUND，路径从框架消息里摘出来并补前导斜杠")
    void mapsNoResourceTo404() {
        ProblemDetail detail = handler.onNoResource(new NoResourceFoundException(
                URI.create("http://localhost:8131/api/nope"), "api/nope"));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(detail.getProperties()).containsEntry("code", "NOT_FOUND");
        assertThat(detail.getDetail()).isEqualTo("资源不存在：/api/nope");
        assertThat(detail.getTitle()).isEqualTo("资源不存在");
    }

    @Test
    @DisplayName("路径本来带前导斜杠 → 404，不重复补")
    void mapsNoResourceWithPrefixedPath() {
        ProblemDetail detail = handler.onNoResource(new NoResourceFoundException(
                URI.create("http://localhost:8131/api/nope"), "/api/nope"));

        assertThat(detail.getDetail()).isEqualTo("资源不存在：/api/nope");
    }

    @Test
    @DisplayName("框架消息里摘不出路径 → 404 只说资源不存在，不回显 null")
    void mapsNoResourceWithoutUsablePath() {
        ProblemDetail detail = handler.onNoResource(new NoResourceFoundException(
                URI.create("http://localhost:8131/api/nope"), ""));

        assertThat(detail.getDetail()).isEqualTo("资源不存在");
    }

    @Test
    @DisplayName("方法不支持 → 405 + METHOD_NOT_ALLOWED，并把支持的方法列出来")
    void mapsMethodNotAllowedTo405() {
        ProblemDetail detail = handler.onMethodNotAllowed(
                new MethodNotAllowedException(HttpMethod.PUT, List.of(HttpMethod.GET, HttpMethod.DELETE)));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED.value());
        assertThat(detail.getProperties()).containsEntry("code", "METHOD_NOT_ALLOWED");
        assertThat(detail.getProperties()).containsEntry("supportedMethods", "DELETE, GET");
        assertThat(detail.getTitle()).isEqualTo("请求方法不支持");
        assertThat(detail.getDetail()).contains("PUT").contains("DELETE, GET");
    }

    @Test
    @DisplayName("方法不支持但没有支持列表 → 405，detail 不带空的「该路径支持：」")
    void mapsMethodNotAllowedWithoutSupportedMethods() {
        ProblemDetail detail = handler.onMethodNotAllowed(
                new MethodNotAllowedException(HttpMethod.PUT, List.of()));

        assertThat(detail.getProperties()).doesNotContainKey("supportedMethods");
        assertThat(detail.getDetail()).isEqualTo("请求方法不支持：PUT");
    }

    @Test
    @DisplayName("内容类型不支持 → 415，detail 和属性里都带上收到的和接受的类型")
    void mapsUnsupportedMediaTypeTo415() {
        ProblemDetail detail = handler.onUnsupportedMediaType(new UnsupportedMediaTypeStatusException(
                MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE.value());
        assertThat(detail.getProperties()).containsEntry("code", "UNSUPPORTED_MEDIA_TYPE");
        assertThat(detail.getProperties()).containsEntry("contentType", "text/plain");
        assertThat(detail.getTitle()).isEqualTo("请求内容类型不支持");
        assertThat(detail.getDetail()).contains("text/plain").contains("application/json");
    }

    @Test
    @DisplayName("内容类型未知 → 415，写「未声明」而不是 null")
    void mapsUnsupportedMediaTypeWithoutContentType() {
        ProblemDetail detail = handler.onUnsupportedMediaType(
                new UnsupportedMediaTypeStatusException("no content type"));

        assertThat(detail.getDetail()).startsWith("不支持的请求内容类型：未声明");
        assertThat(detail.getProperties()).doesNotContainKey("contentType");
    }

    @Test
    @DisplayName("Accept 满足不了 → 406 + NOT_ACCEPTABLE，并列出接口能产出的类型")
    void mapsNotAcceptableTo406() {
        ProblemDetail detail = handler.onNotAcceptable(
                new NotAcceptableStatusException(List.of(MediaType.APPLICATION_JSON)));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.NOT_ACCEPTABLE.value());
        assertThat(detail.getProperties()).containsEntry("code", "NOT_ACCEPTABLE");
        assertThat(detail.getTitle()).isEqualTo("无法满足 Accept");
        assertThat(detail.getDetail()).contains("application/json");
    }

    @Test
    @DisplayName("406 但框架给不出可产出类型 → 只说无法满足 Accept")
    void mapsNotAcceptableWithoutSupportedTypes() {
        ProblemDetail detail = handler.onNotAcceptable(new NotAcceptableStatusException("no types"));

        assertThat(detail.getDetail()).isEqualTo("无法按 Accept 指定的类型返回");
        assertThat(detail.getProperties()).containsEntry("code", "NOT_ACCEPTABLE");
    }

    @Test
    @DisplayName("普通 TypeMismatchException（不是带参数名的那种）→ 400，值/类型照样给出来")
    void mapsPlainTypeMismatchTo400() {
        ProblemDetail detail = handler.onUnreadable(new ServerWebInputException(
                "Type mismatch.", null, new TypeMismatchException("xy", Integer.class)));

        assertThat(detail.getProperties()).containsEntry("parameter", "未知参数");
        assertThat(detail.getProperties()).containsEntry("rejectedValue", "xy");
        assertThat(detail.getDetail()).isEqualTo("参数 未知参数 的取值不合法：xy，需要 Integer");
    }

    @Test
    @DisplayName("原因链里的 NumberFormatException 没有消息 → 按请求体不合法处理，不瞎猜参数")
    void ignoresNumberFormatWithoutMessage() {
        ProblemDetail detail = handler.onUnreadable(new ServerWebInputException(
                "Failed to read HTTP message", null, new NumberFormatException()));

        assertThat(detail.getProperties()).containsEntry("code", "INVALID_BODY");
    }

    @Test
    @DisplayName("query 参数类型错 → 400，参数名/收到的值/目标类型全给出来")
    void mapsParameterTypeMismatchTo400() throws NoSuchMethodException {
        Method sample = Sample.class.getDeclaredMethod("ranking", Integer.class);
        MethodArgumentTypeMismatchException mismatch = new MethodArgumentTypeMismatchException(
                "abc", Integer.class, "top", new MethodParameter(sample, 0), null);

        ProblemDetail detail = handler.onUnreadable(
                new ServerWebInputException("Type mismatch.", new MethodParameter(sample, 0), mismatch));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(detail.getProperties()).containsEntry("code", "INVALID_ARGUMENT");
        assertThat(detail.getProperties()).containsEntry("parameter", "top");
        assertThat(detail.getProperties()).containsEntry("rejectedValue", "abc");
        assertThat(detail.getTitle()).isEqualTo("请求参数不合法");
        assertThat(detail.getDetail()).isEqualTo("参数 top 的取值不合法：abc，需要 Integer");
    }

    @Test
    @DisplayName("参数类型错但拿不到方法参数 → 400，文案里不出现 null")
    void mapsParameterTypeMismatchWithoutMethodParameter() {
        ProblemDetail detail = handler.onUnreadable(new ServerWebInputException(
                "Type mismatch.", null, new NumberFormatException("For input string: \"abc\"")));

        assertThat(detail.getProperties()).containsEntry("parameter", "未知参数");
        assertThat(detail.getProperties()).containsEntry("rejectedValue", "abc");
        assertThat(detail.getDetail()).doesNotContain("null");
    }

    @Test
    @DisplayName("请求体读不出来 → 400 + INVALID_BODY，不冒充成「参数取值不合法」")
    void mapsUnreadableBodyTo400() throws NoSuchMethodException {
        Method sample = Sample.class.getDeclaredMethod("login", String.class);

        ProblemDetail detail = handler.onUnreadable(new ServerWebInputException(
                "Failed to read HTTP message", new MethodParameter(sample, 0), new IllegalStateException("bad json")));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(detail.getProperties()).containsEntry("code", "INVALID_BODY");
        assertThat(detail.getTitle()).isEqualTo("请求体不合法");
        assertThat(detail.getDetail()).startsWith("请求体不合法");
    }

    @Test
    @DisplayName("原因链自己指向自己时不死循环，按请求体不合法处理")
    void survivesSelfReferencingCauseChain() {
        RuntimeException loop = new RuntimeException("loop") {
            @Override
            public synchronized Throwable getCause() {
                return this;
            }
        };

        ProblemDetail detail = handler.onUnreadable(
                new ServerWebInputException("Failed to read HTTP message", null, loop));

        assertThat(detail.getProperties()).containsEntry("code", "INVALID_BODY");
    }

    @Test
    @DisplayName("NumberFormatException → 400，正文不能残留 Java 的 For input string 原文")
    void mapsNumberFormatTo400() {
        ProblemDetail detail = handler.onNumberFormat(new NumberFormatException("For input string: \"abc\""));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(detail.getProperties()).containsEntry("code", "INVALID_ARGUMENT");
        assertThat(detail.getProperties()).containsEntry("rejectedValue", "abc");
        assertThat(detail.getTitle()).isEqualTo("请求参数不合法");
        assertThat(detail.getDetail()).isEqualTo("参数取值不合法：abc，需要整数");
    }

    @Test
    @DisplayName("NumberFormatException 没有消息 → 400，值写未知而不是空字符串")
    void mapsNumberFormatWithoutMessage() {
        ProblemDetail detail = handler.onNumberFormat(new NumberFormatException());

        assertThat(detail.getProperties()).containsEntry("rejectedValue", "未知");
        assertThat(detail.getDetail()).isEqualTo("参数取值不合法：未知，需要整数");
    }

    @Test
    @DisplayName("路径摘取：消息里能摘到就用消息，摘不到退到 instance，都没有给空串")
    void resolvesResourcePathFromMessageOrInstance() {
        assertThat(ApiExceptionHandler.resourcePathOf(
                "No static resource api/nope for request 'http://localhost:8131/api/nope'", null))
                .isEqualTo("api/nope");
        assertThat(ApiExceptionHandler.resourcePathOf("boom", URI.create("http://localhost:8131/api/other")))
                .isEqualTo("/api/other");
        assertThat(ApiExceptionHandler.resourcePathOf("boom", URI.create("mailto:nobody"))).isEmpty();
        assertThat(ApiExceptionHandler.resourcePathOf(null, null)).isEmpty();
    }

    @Test
    @DisplayName("参数名：优先用方法参数名，其次用类型不匹配异常里的名字，都拿不到写未知参数")
    void resolvesParameterName() throws NoSuchMethodException {
        Method sample = Sample.class.getDeclaredMethod("ranking", Integer.class);
        MethodParameter parameter = new MethodParameter(sample, 0);

        assertThat(ApiExceptionHandler.parameterNameOf(parameter, null)).isEqualTo("top");
        assertThat(ApiExceptionHandler.parameterNameOf(null, new MethodArgumentTypeMismatchException(
                "abc", Integer.class, "top", parameter, null))).isEqualTo("top");
        assertThat(ApiExceptionHandler.parameterNameOf(null, null)).isEqualTo("未知参数");
    }

    @Test
    @DisplayName("参数名：方法参数名和异常里的名字都是 null 时，不能把 null 拼进给调用方看的文案")
    void fallsBackWhenBothNamesAreNull() {
        // 编译时没带 -parameters（或参数被 lambda 抹掉）时 getParameterName() 会是 null
        MethodParameter unnamed = mock(MethodParameter.class);

        assertThat(ApiExceptionHandler.parameterNameOf(unnamed,
                new MethodArgumentTypeMismatchException("abc", Integer.class, null, unnamed, null)))
                .isEqualTo("未知参数");
        // 异常是 TypeMismatchException 但不是按参数名的那种，instanceof 分支进不去
        assertThat(ApiExceptionHandler.parameterNameOf(null,
                new TypeMismatchException("abc", Integer.class)))
                .isEqualTo("未知参数");
    }

    /** 只为拿 MethodParameter 而存在的假控制器方法。 */
    private static class Sample {

        void ranking(Integer top) {
        }

        void login(String body) {
        }
    }
}