package org.asura.webflux.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.net.URI;
import java.util.List;
import org.asura.webflux.exception.RoomNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.TypeMismatchException;
import org.springframework.core.MethodParameter;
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
 * 错误体是 RFC 9457 结构，客户端靠 {@code status} 与 {@code code} 分支。
 *
 * <p>两条断言缺一不可：{@code status} 决定 HTTP 状态码，{@code code} 是给程序判断的稳定标识。
 * 只断言标题的话，把 404 写成 400 也照样绿。</p>
 *
 * <p>框架 4xx 的用例是这一轮补的：404/405/415/406 以前不接，会落到 Boot 默认体
 * {@code {timestamp,path,status,error}}，和这里的 {@code problem+json} 是两套形状，
 * {@code error} 还是英文。</p>
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("机房不存在 → 404 + ROOM_NOT_FOUND，消息里带编号")
    void mapsRoomNotFound() {
        ProblemDetail detail = handler.onRoomNotFound(new RoomNotFoundException("xx-9"));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(detail.getTitle()).isEqualTo("机房不存在");
        assertThat(detail.getDetail()).contains("xx-9");
        assertThat(detail.getProperties()).containsEntry("code", "ROOM_NOT_FOUND");
    }

    @Test
    @DisplayName("参数不合法 → 400 + INVALID_ARGUMENT，且把原因带回给调用方")
    void mapsInvalidArgument() {
        ProblemDetail detail = handler.onInvalidArgument(new IllegalArgumentException("温度超出合理范围: 300.0"));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(detail.getTitle()).isEqualTo("请求参数不合法");
        assertThat(detail.getDetail()).contains("温度超出合理范围");
        assertThat(detail.getProperties()).containsEntry("code", "INVALID_ARGUMENT");
    }

    @Test
    @DisplayName("请求体读不出来（原因链里没有类型信息）→ 400 + INVALID_BODY，而不是没有 code 的默认体")
    void mapsUnreadableInput() {
        ServerWebInputException error = new ServerWebInputException("Failed to read HTTP message");

        ProblemDetail detail = handler.onUnreadableInput(error);

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(detail.getProperties()).containsEntry("code", "INVALID_BODY");
        // 原始异常消息不外泄给调用方
        assertThat(detail.getDetail()).doesNotContain("Failed to read HTTP message");
    }

    @Test
    @DisplayName("两个错误码不同：客户端不能靠 status 区分两类失败之外的东西")
    void usesDistinctCodes() {
        String notFound = (String) handler.onRoomNotFound(new RoomNotFoundException("a")).getProperties().get("code");
        String invalid = (String) handler.onInvalidArgument(new IllegalArgumentException("b")).getProperties().get("code");

        assertThat(notFound).isNotEqualTo(invalid);
    }

    @Test
    @DisplayName("路径不存在 → 404 + NOT_FOUND，路径从框架消息里摘出来并补前导斜杠")
    void mapsNoResourceTo404() {
        ProblemDetail detail = handler.onNoResource(new NoResourceFoundException(
                URI.create("http://localhost:8130/api/nope"), "api/nope"));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(detail.getProperties()).containsEntry("code", "NOT_FOUND");
        assertThat(detail.getDetail()).isEqualTo("资源不存在：/api/nope");
        assertThat(detail.getTitle()).isEqualTo("资源不存在");
    }

    @Test
    @DisplayName("路径本来带前导斜杠 → 404，不重复补")
    void mapsNoResourceWithPrefixedPath() {
        ProblemDetail detail = handler.onNoResource(new NoResourceFoundException(
                URI.create("http://localhost:8130/api/nope"), "/api/nope"));

        assertThat(detail.getDetail()).isEqualTo("资源不存在：/api/nope");
    }

    @Test
    @DisplayName("框架消息里摘不出路径 → 404 只说资源不存在，不回显 null")
    void mapsNoResourceWithoutUsablePath() {
        ProblemDetail detail = handler.onNoResource(new NoResourceFoundException(
                URI.create("http://localhost:8130/api/nope"), ""));

        assertThat(detail.getDetail()).isEqualTo("资源不存在");
    }

    @Test
    @DisplayName("方法不支持 → 405 + METHOD_NOT_ALLOWED，并把支持的方法列出来")
    void mapsMethodNotAllowedTo405() {
        ProblemDetail detail = handler.onMethodNotAllowed(
                new MethodNotAllowedException(HttpMethod.PUT, List.of(HttpMethod.GET)));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED.value());
        assertThat(detail.getProperties()).containsEntry("code", "METHOD_NOT_ALLOWED");
        assertThat(detail.getProperties()).containsEntry("supportedMethods", "GET");
        assertThat(detail.getTitle()).isEqualTo("请求方法不支持");
        assertThat(detail.getDetail()).isEqualTo("请求方法不支持：PUT，该路径支持：GET");
    }

    @Test
    @DisplayName("方法不支持但没有支持列表 → 405，detail 不带空的「该路径支持：」")
    void mapsMethodNotAllowedWithoutSupportedMethods() {
        ProblemDetail detail = handler.onMethodNotAllowed(
                new MethodNotAllowedException(HttpMethod.POST, List.of()));

        assertThat(detail.getProperties()).doesNotContainKey("supportedMethods");
        assertThat(detail.getDetail()).isEqualTo("请求方法不支持：POST");
    }

    @Test
    @DisplayName("内容类型不支持 → 415，detail 和属性里都带上收到的和接受的类型")
    void mapsUnsupportedMediaTypeTo415() {
        ProblemDetail detail = handler.onUnsupportedMediaType(new UnsupportedMediaTypeStatusException(
                MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE.value());
        assertThat(detail.getProperties()).containsEntry("code", "UNSUPPORTED_MEDIA_TYPE");
        // title 是前端提示条直接显示的文案：只断言 code 时，删掉 setTitle 客户端只能看到 "Unsupported Media Type"
        assertThat(detail.getTitle()).isEqualTo("请求内容类型不支持");
        assertThat(detail.getProperties()).containsEntry("contentType", "text/plain");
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
                new NotAcceptableStatusException(List.of(MediaType.TEXT_EVENT_STREAM)));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.NOT_ACCEPTABLE.value());
        assertThat(detail.getProperties()).containsEntry("code", "NOT_ACCEPTABLE");
        assertThat(detail.getTitle()).isEqualTo("无法满足 Accept");
        assertThat(detail.getDetail()).contains("text/event-stream");
    }

    @Test
    @DisplayName("406 但框架给不出可产出类型 → 只说无法满足 Accept")
    void mapsNotAcceptableWithoutSupportedTypes() {
        ProblemDetail detail = handler.onNotAcceptable(new NotAcceptableStatusException("no types"));

        assertThat(detail.getDetail()).isEqualTo("无法按 Accept 指定的类型返回");
        assertThat(detail.getProperties()).containsEntry("code", "NOT_ACCEPTABLE");
    }

    @Test
    @DisplayName("query 参数类型错 → 400，参数名/收到的值/目标类型全给出来")
    void mapsParameterTypeMismatchTo400() throws NoSuchMethodException {
        Method sample = Sample.class.getDeclaredMethod("stream", String.class, Integer.class);
        MethodParameter parameter = new MethodParameter(sample, 1);
        MethodArgumentTypeMismatchException mismatch = new MethodArgumentTypeMismatchException(
                "abc", Integer.class, "max", parameter, null);

        ProblemDetail detail = handler.onUnreadableInput(
                new ServerWebInputException("Type mismatch.", parameter, mismatch));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(detail.getProperties()).containsEntry("code", "INVALID_ARGUMENT");
        assertThat(detail.getProperties()).containsEntry("parameter", "max");
        assertThat(detail.getProperties()).containsEntry("rejectedValue", "abc");
        assertThat(detail.getTitle()).isEqualTo("请求参数不合法");
        assertThat(detail.getDetail()).isEqualTo("参数 max 的取值不合法：abc，需要 Integer");
    }

    @Test
    @DisplayName("参数类型错但拿不到方法参数 → 400，文案里不出现 null")
    void mapsParameterTypeMismatchWithoutMethodParameter() {
        ProblemDetail detail = handler.onUnreadableInput(new ServerWebInputException(
                "Type mismatch.", null, new NumberFormatException("For input string: \"abc\"")));

        assertThat(detail.getProperties()).containsEntry("parameter", "未知参数");
        assertThat(detail.getProperties()).containsEntry("rejectedValue", "abc");
        assertThat(detail.getDetail()).doesNotContain("null");
    }

    @Test
    @DisplayName("普通 TypeMismatchException（不带参数名）→ 400，值/类型照样给出来")
    void mapsPlainTypeMismatchTo400() {
        ProblemDetail detail = handler.onUnreadableInput(new ServerWebInputException(
                "Type mismatch.", null, new TypeMismatchException("xy", Integer.class)));

        assertThat(detail.getProperties()).containsEntry("parameter", "未知参数");
        assertThat(detail.getProperties()).containsEntry("rejectedValue", "xy");
        assertThat(detail.getDetail()).isEqualTo("参数 未知参数 的取值不合法：xy，需要 Integer");
    }

    @Test
    @DisplayName("请求体读不出来 → 400 + INVALID_BODY，不冒充成「参数取值不合法」")
    void mapsUnreadableBodyTo400() throws NoSuchMethodException {
        Method sample = Sample.class.getDeclaredMethod("login", String.class);

        ProblemDetail detail = handler.onUnreadableInput(new ServerWebInputException(
                "Failed to read HTTP message", new MethodParameter(sample, 0), new IllegalStateException("bad json")));

        assertThat(detail.getProperties()).containsEntry("code", "INVALID_BODY");
        assertThat(detail.getDetail()).startsWith("请求体不合法");
        assertThat(detail.getTitle()).isEqualTo("请求体不合法");
    }

    @Test
    @DisplayName("原因链里的 NumberFormatException 没有消息 → 按请求体不合法处理，不瞎猜参数")
    void ignoresNumberFormatWithoutMessage() {
        ProblemDetail detail = handler.onUnreadableInput(new ServerWebInputException(
                "Failed to read HTTP message", null, new NumberFormatException()));

        assertThat(detail.getProperties()).containsEntry("code", "INVALID_BODY");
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

        ProblemDetail detail = handler.onUnreadableInput(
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
                "No static resource api/nope for request 'http://localhost:8130/api/nope'", null))
                .isEqualTo("api/nope");
        assertThat(ApiExceptionHandler.resourcePathOf("boom", URI.create("http://localhost:8130/api/other")))
                .isEqualTo("/api/other");
        assertThat(ApiExceptionHandler.resourcePathOf("boom", URI.create("mailto:nobody"))).isEmpty();
        assertThat(ApiExceptionHandler.resourcePathOf(null, null)).isEmpty();
    }

    @Test
    @DisplayName("参数名：优先用方法参数名，其次用类型不匹配异常里的名字，都拿不到写未知参数")
    void resolvesParameterName() throws NoSuchMethodException {
        Method sample = Sample.class.getDeclaredMethod("stream", String.class, Integer.class);
        MethodParameter parameter = new MethodParameter(sample, 1);

        assertThat(ApiExceptionHandler.parameterNameOf(parameter, null)).isEqualTo("max");
        assertThat(ApiExceptionHandler.parameterNameOf(null, new MethodArgumentTypeMismatchException(
                "abc", Integer.class, "max", parameter, null))).isEqualTo("max");
        assertThat(ApiExceptionHandler.parameterNameOf(null, null)).isEqualTo("未知参数");
    }

    @Test
    @DisplayName("拿不到方法参数名时不要拼出「null 的取值不合法」：退回异常里的名字，再退回未知参数")
    void fallsBackWhenParameterNameIsUnavailable() throws NoSuchMethodException {
        Method sample = Sample.class.getDeclaredMethod("stream", String.class, Integer.class);
        // 模拟没开 -parameters 编译的类：MethodParameter 拿不到名字
        MethodParameter nameless = new MethodParameter(sample, 1) {
            @Override
            public String getParameterName() {
                return null;
            }
        };

        assertThat(ApiExceptionHandler.parameterNameOf(nameless, null)).isEqualTo("未知参数");
        assertThat(ApiExceptionHandler.parameterNameOf(null, new MethodArgumentTypeMismatchException(
                "abc", Integer.class, null, null, null))).isEqualTo("未知参数");
        assertThat(ApiExceptionHandler.parameterNameOf(nameless, new MethodArgumentTypeMismatchException(
                "abc", Integer.class, "max", null, null))).isEqualTo("max");
    }

    /** 只为拿 MethodParameter 而存在的假控制器方法。 */
    private static class Sample {

        void stream(String roomId, Integer max) {
        }

        void login(String body) {
        }
    }
}