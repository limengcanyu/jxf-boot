package org.asura.rocketmq.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import org.asura.rocketmq.domain.TraceStatus;
import org.asura.rocketmq.exception.ParcelNotFoundException;
import org.asura.rocketmq.exception.TracePublishException;
import org.asura.rocketmq.exception.TraceRejectedException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.asura.rocketmq.web.dto.TraceRecordRequest;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.exc.InvalidFormatException;

/**
 * 状态码的划分是有意的：请求问题（400/404）和中间件不可用（503）要分开，
 * 后者调用方应该重试，前者重试多少次都没用。混成 500 会让调用方直接放弃。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("业务规则不满足 → 400，标题「轨迹不合法」")
    void rejected() {
        ProblemDetail detail = handler.onRejected(new TraceRejectedException("EXCEPTION 状态请走 /alerts 接口"));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(detail.getTitle()).isEqualTo("轨迹不合法");
        assertThat(detail.getDetail()).contains("/alerts");
    }

    @Test
    @DisplayName("运单不存在 → 404")
    void notFound() {
        ProblemDetail detail = handler.onNotFound(new ParcelNotFoundException("WB-X"));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(detail.getTitle()).isEqualTo("运单不存在");
        assertThat(detail.getDetail()).contains("WB-X");
    }

    @Test
    @DisplayName("字段校验失败 → 400，逐条列出「字段 + 原因」，多条用分号拼")
    void invalidRequest() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "traceRecordRequest");
        binding.addError(new FieldError("traceRecordRequest", "sequence", "must be greater than 0"));
        binding.addError(new FieldError("traceRecordRequest", "location", "must not be blank"));
        Method method = String.class.getDeclaredMethod("substring", int.class);
        MethodArgumentNotValidException exception =
                new MethodArgumentNotValidException(new MethodParameter(method, 0), binding);

        ProblemDetail detail = handler.onInvalidRequest(exception);

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(detail.getTitle()).isEqualTo("请求参数不合法");
        assertThat(detail.getDetail())
                .contains("sequence must be greater than 0")
                .contains("location must not be blank");
    }

    @Test
    @DisplayName("校验失败但没有字段级错误时给兜底文案，不能返回空 detail")
    void invalidRequestWithoutFieldErrors() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "traceRecordRequest");
        Method method = String.class.getDeclaredMethod("substring", int.class);
        MethodArgumentNotValidException exception =
                new MethodArgumentNotValidException(new MethodParameter(method, 0), binding);

        assertThat(handler.onInvalidRequest(exception).getDetail()).isEqualTo("请求参数不合法");
    }

    @Test
    @DisplayName("请求体不是合法 JSON → 400，文案只说 JSON 结构问题（不冒充枚举错误）")
    void unreadableBody() {
        ProblemDetail detail = handler.onUnreadable(new HttpMessageNotReadableException(
                "bad json", mock(org.springframework.http.HttpInputMessage.class)));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(detail.getTitle()).isEqualTo("请求体不合法");
        assertThat(detail.getDetail()).isEqualTo("请求体缺失或不是合法的 JSON");
    }

    @Test
    @DisplayName("小数给 sequence：400 点名字段与收到的值，不当成“不是合法的 JSON”")
    void fractionalSequenceIsNamed() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException("JSON parse error",
                new IllegalArgumentException("Cannot coerce Floating-point value (1.9) to `int` value"
                        + " (through reference chain: org.asura.rocketmq.web.dto.TraceRecordRequest[\"sequence\"])"),
                mock(org.springframework.http.HttpInputMessage.class));

        ProblemDetail detail = handler.onUnreadable(e);

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(detail.getTitle()).isEqualTo("参数类型不对");
        assertThat(detail.getDetail()).isEqualTo("字段 sequence 只能是整数，收到小数 1.9");
        assertThat(detail.getProperties())
                .containsEntry("field", "sequence")
                .containsEntry("rejectedValue", "1.9");
    }

    @Test
    @DisplayName("小数给整数字段但拿不到引用链：说“该字段”")
    void fractionalValueWithoutReferenceChain() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException("JSON parse error",
                new IllegalArgumentException("Cannot coerce Floating-point value (0.5) to `long` value"),
                mock(org.springframework.http.HttpInputMessage.class));

        assertThat(handler.onUnreadable(e).getDetail()).isEqualTo("字段 该字段 只能是整数，收到小数 0.5");
    }

    @Test
    @DisplayName("status 传了枚举里没有的值 → 400，点名字段、收到的值，并列出合法取值")
    void invalidEnumValueListsAllowedValues() {
        InvalidFormatException invalid = enumMismatch("BOGUS");

        HttpMessageNotReadableException wrapped = mock(HttpMessageNotReadableException.class);
        when(wrapped.getMostSpecificCause()).thenReturn(invalid);

        ProblemDetail detail = handler.onUnreadable(wrapped);

        // 改前这里和"坏 JSON"共用一句话：调用方知道有问题，但不知道该填什么
        assertThat(detail.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(detail.getTitle()).isEqualTo("参数取值不合法");
        assertThat(detail.getDetail())
                .isEqualTo("参数 status 的取值不合法：BOGUS，只接受：" + allowedStatuses());
        assertThat(detail.getProperties())
                .containsEntry("parameter", "status")
                .containsEntry("rejectedValue", "BOGUS");
    }

    @Test
    @DisplayName("非枚举字段格式错（如数字写成文字）不算枚举错误，仍走「请求体不合法」")
    void nonEnumFormatErrorFallsBackToGeneric() {
        HttpMessageNotReadableException wrapped = mock(HttpMessageNotReadableException.class);
        when(wrapped.getMostSpecificCause()).thenReturn(mock(InvalidFormatException.class));

        ProblemDetail detail = handler.onUnreadable(wrapped);

        assertThat(detail.getTitle()).isEqualTo("请求体不合法");
        assertThat(detail.getDetail()).doesNotContain("只接受");
    }

    @Test
    @DisplayName("拿不到字段路径时写「未知」，不编字段名")
    void invalidEnumWithoutPathSaysUnknown() {
        InvalidFormatException withoutPath = mock(InvalidFormatException.class);
        org.mockito.Mockito.<Class<?>>when(withoutPath.getTargetType()).thenReturn(TraceStatus.class);
        when(withoutPath.getValue()).thenReturn("BOGUS");
        when(withoutPath.getPath()).thenReturn(List.of());

        HttpMessageNotReadableException wrapped = mock(HttpMessageNotReadableException.class);
        when(wrapped.getMostSpecificCause()).thenReturn(withoutPath);

        assertThat(handler.onUnreadable(wrapped).getDetail())
                .startsWith("参数 未知 的取值不合法：BOGUS");
    }

    @Test
    @DisplayName("引用链里只有空白名：跳过它写「未知」，不能把空格当字段名回给调用方")
    void blankPropertyNamesAreSkipped() {
        InvalidFormatException invalid = mock(InvalidFormatException.class);
        org.mockito.Mockito.<Class<?>>when(invalid.getTargetType()).thenReturn(TraceStatus.class);
        when(invalid.getValue()).thenReturn("BOGUS");
        JacksonException.Reference blankOnly = reference("   ");
        when(invalid.getPath()).thenReturn(List.of(blankOnly));

        HttpMessageNotReadableException wrapped = mock(HttpMessageNotReadableException.class);
        when(wrapped.getMostSpecificCause()).thenReturn(invalid);

        assertThat(handler.onUnreadable(wrapped).getDetail()).startsWith("参数 未知 的取值不合法：BOGUS");
    }

    @Test
    @DisplayName("路径不存在 → 404，前导斜杠有无、空白、null 都归一成 /xxx")
    void unknownPathNormalizesPath() {
        ProblemDetail absolute = handler.onUnknownPath(
                new NoResourceFoundException(HttpMethod.GET, "No static resource api/nope", "/api/nope"));
        ProblemDetail relative = handler.onUnknownPath(
                new NoResourceFoundException(HttpMethod.GET, "No static resource api/nope", "api/nope"));
        ProblemDetail blank = handler.onUnknownPath(
                new NoResourceFoundException(HttpMethod.GET, "No static resource", ""));

        NoResourceFoundException nullPath = mock(NoResourceFoundException.class);
        when(nullPath.getResourcePath()).thenReturn(null);

        assertThat(absolute.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(absolute.getTitle()).isEqualTo("资源不存在");
        // 不能无条件补斜杠：getResourcePath() 已带斜杠时再拼一个就成了 //api/nope
        assertThat(absolute.getDetail()).isEqualTo("资源不存在：/api/nope");
        assertThat(relative.getDetail()).isEqualTo("资源不存在：/api/nope");
        assertThat(blank.getDetail()).isEqualTo("资源不存在：/");
        assertThat(handler.onUnknownPath(nullPath).getDetail()).isEqualTo("资源不存在：/");
    }

    @Test
    @DisplayName("动词不对 → 405，点名收到的方法并列出支持哪些；列表缺失/为空都写未知")
    void methodNotSupportedListsSupportedMethods() {
        ProblemDetail withList = handler.onMethodNotSupported(
                new HttpRequestMethodNotSupportedException("DELETE", List.of("GET", "POST")));

        HttpRequestMethodNotSupportedException noList = mock(HttpRequestMethodNotSupportedException.class);
        when(noList.getMethod()).thenReturn("PUT");
        when(noList.getSupportedHttpMethods()).thenReturn(null);

        HttpRequestMethodNotSupportedException emptyList = mock(HttpRequestMethodNotSupportedException.class);
        when(emptyList.getMethod()).thenReturn("PATCH");
        when(emptyList.getSupportedHttpMethods()).thenReturn(Set.of());

        assertThat(withList.getStatus()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED.value());
        assertThat(withList.getTitle()).isEqualTo("请求方法不支持");
        assertThat(withList.getDetail()).isEqualTo("请求方法不支持：DELETE，该路径支持：[GET, POST]");
        assertThat(handler.onMethodNotSupported(noList).getDetail())
                .isEqualTo("请求方法不支持：PUT，该路径支持：未知");
        assertThat(handler.onMethodNotSupported(emptyList).getDetail())
                .isEqualTo("请求方法不支持：PATCH，该路径支持：未知");
    }

    @Test
    @DisplayName("Content-Type 不对 → 415，点名收到的类型并列出接受哪些")
    void mediaTypeNotSupportedListsAcceptedTypes() {
        ProblemDetail withList = handler.onMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)));
        ProblemDetail withoutList = handler.onMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException("不支持的媒体类型"));

        assertThat(withList.getStatus()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE.value());
        assertThat(withList.getTitle()).isEqualTo("Content-Type 不支持");
        assertThat(withList.getDetail()).contains("text/plain").contains("application/json");
        assertThat(withoutList.getDetail()).contains("未知");
    }

    @Test
    @DisplayName("Accept 满足不了 → 406，body 不再是空的，且仍是 ProblemDetail 形状")
    void notAcceptableAlwaysCarriesBody() {
        ResponseEntity<byte[]> withList = handler.onNotAcceptable(
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.TEXT_PLAIN)));
        ResponseEntity<byte[]> withoutList = handler.onNotAcceptable(
                new HttpMediaTypeNotAcceptableException("无法协商"));

        String body = new String(withList.getBody(), StandardCharsets.UTF_8);

        assertThat(withList.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(withList.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(body).contains("\"status\":406").contains("无法满足 Accept").contains("text/plain");
        assertThat(new String(withoutList.getBody(), StandardCharsets.UTF_8)).contains("未知");
    }

    @Test
    @DisplayName("broker 不可用 → 503，且不把内部细节（namesrv 地址、异常栈）泄露给调用方")
    void publishFailure() {
        ProblemDetail detail = handler.onPublishFailure(
                new TracePublishException("发送轨迹失败: waybillNo=WB-1, namesrv=127.0.0.1:9876"));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
        assertThat(detail.getTitle()).isEqualTo("发送失败");
        assertThat(detail.getDetail()).doesNotContain("namesrv").contains("稍后重试");
    }

    /** 用真 ObjectMapper 造一个真的 InvalidFormatException，避免手写桩把路径也造错。 */
    private static InvalidFormatException enumMismatch(String raw) {
        try {
            new tools.jackson.databind.ObjectMapper()
                    .readValue("{\"status\":\"" + raw + "\"}", TraceRecordRequest.class);
        } catch (InvalidFormatException e) {
            return e;
        } catch (Exception e) {
            throw new IllegalStateException("期望 InvalidFormatException，实际 " + e.getClass(), e);
        }
        throw new IllegalStateException("没有抛出异常，说明 " + raw + " 被当成了合法枚举值");
    }

    private static String allowedStatuses() {
        return java.util.Arrays.stream(TraceStatus.values())
                .map(Enum::name)
                .collect(java.util.stream.Collectors.joining(", "));
    }

    @Test
    @DisplayName("目标类型不是枚举时走通用文案：不硬编「只接受」")
    void nonEnumTargetTypeFallsBackToGeneric() {
        InvalidFormatException invalid = mock(InvalidFormatException.class);
        org.mockito.Mockito.<Class<?>>when(invalid.getTargetType()).thenReturn(String.class);

        HttpMessageNotReadableException wrapped = mock(HttpMessageNotReadableException.class);
        when(wrapped.getMostSpecificCause()).thenReturn(invalid);

        ProblemDetail detail = handler.onUnreadable(wrapped);

        assertThat(detail.getTitle()).isEqualTo("请求体不合法");
        assertThat(detail.getDetail()).doesNotContain("只接受");
    }

    @Test
    @DisplayName("嵌套路径取最后一个非空属性名：报的是 status 而不是外层 traces")
    void nestedPathTakesInnermostField() {
        InvalidFormatException invalid = mock(InvalidFormatException.class);
        org.mockito.Mockito.<Class<?>>when(invalid.getTargetType()).thenReturn(TraceStatus.class);
        when(invalid.getValue()).thenReturn("BOGUS");
        // 引用要先建好再 stub getPath：在 thenReturn 的参数里再调 when(...) 是嵌套 stubbing，
        // Mockito 会以 UnfinishedStubbing 失败
        JacksonException.Reference outer = reference("traces");
        JacksonException.Reference indexOnly = reference(null);
        JacksonException.Reference blankName = reference("   ");
        JacksonException.Reference inner = reference("status");
        when(invalid.getPath()).thenReturn(List.of(outer, indexOnly, blankName, inner));

        HttpMessageNotReadableException wrapped = mock(HttpMessageNotReadableException.class);
        when(wrapped.getMostSpecificCause()).thenReturn(invalid);

        assertThat(handler.onUnreadable(wrapped).getDetail()).startsWith("参数 status 的取值不合法");
    }

    private static JacksonException.Reference reference(String propertyName) {
        JacksonException.Reference reference = mock(JacksonException.Reference.class);
        when(reference.getPropertyName()).thenReturn(propertyName);
        return reference;
    }
}
