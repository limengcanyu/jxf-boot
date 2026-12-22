package org.asura.skywalking.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;

import org.asura.skywalking.dto.response.CommonResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 统一异常出口，纯单元（不起 Spring）。
 *
 * <p>每条同时断言 HTTP 状态与 body 里的 code：这个模块整改前的最大问题就是"HTTP 200 + code 404"，
 * 前端只判断 HTTP 状态会把失败当成功。两处分别由 {@code ResponseEntity.status} 和
 * {@code CommonResponse.error} 写入，只断言一半等于没测。
 *
 * <p>另有两条专门钉住降级：未知业务码（{@code HttpStatus.resolve} 返回 null）不能直接
 * {@code HttpStatus.valueOf}，那会从"异常处理"变成"处理异常时再抛异常"。
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    private static MethodParameter anyMethodParameter() throws Exception {
        Method method = String.class.getMethod("equals", Object.class);
        return new MethodParameter(method, 0);
    }

    private static void assertEnvelope(ResponseEntity<CommonResponse<Void>> response,
                                       HttpStatus status, int code, String message) {
        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo(code);
        assertThat(response.getBody().message()).isEqualTo(message);
        assertThat(response.getBody().data()).isNull();
    }

    @Test
    @DisplayName("业务异常：HTTP 状态取自 code，body 的 code 与 message 原样带回")
    void handlesBusinessException() {
        ResponseEntity<CommonResponse<Void>> response =
                handler.handleBusinessException(BusinessException.notFound("用户", 42L));

        assertEnvelope(response, HttpStatus.NOT_FOUND, 404, "用户不存在，ID: 42");
    }

    @Test
    @DisplayName("未知业务码：降级成 500，不能在处理异常时再抛 IllegalArgumentException")
    void unknownCodeDegradesToInternalServerError() {
        ResponseEntity<CommonResponse<Void>> response =
                handler.handleBusinessException(new BusinessException(499, "未知业务码"));

        assertEnvelope(response, HttpStatus.INTERNAL_SERVER_ERROR, 499, "未知业务码");
    }

    @Test
    @DisplayName("参数校验失败：多条字段错误用逗号拼接，先出现的不被后出现的盖掉")
    void handlesValidationWithMultipleErrors() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "request");
        binding.addError(new FieldError("request", "username", "用户名不能为空"));
        binding.addError(new FieldError("request", "email", "邮箱格式不正确"));

        ResponseEntity<CommonResponse<Void>> response = handler.handleValidationException(
                new MethodArgumentNotValidException(anyMethodParameter(), binding));

        assertEnvelope(response, HttpStatus.BAD_REQUEST, 400, "用户名不能为空, 邮箱格式不正确");
    }

    @Test
    @DisplayName("缺少请求参数：400 并带出参数名")
    void handlesMissingParameter() {
        ResponseEntity<CommonResponse<Void>> response = handler.handleMissingParameter(
                new MissingServletRequestParameterException("keyword", "String"));

        assertEnvelope(response, HttpStatus.BAD_REQUEST, 400, "缺少必要参数: keyword");
    }

    @Test
    @DisplayName("参数类型不匹配：400 并带出参数名（路径里的 abc 转不成 Long）")
    void handlesTypeMismatch() throws Exception {
        ResponseEntity<CommonResponse<Void>> response = handler.handleTypeMismatch(
                new MethodArgumentTypeMismatchException("abc", Long.class, "id",
                        anyMethodParameter(), new NumberFormatException("abc")));

        assertEnvelope(response, HttpStatus.BAD_REQUEST, 400, "参数类型错误: id");
    }

    @Test
    @DisplayName("请求体不可读：400 固定文案，不回显 Jackson 的解析细节")
    void handlesNotReadableBody() {
        ResponseEntity<CommonResponse<Void>> response = handler.handleNotReadable(
                new HttpMessageNotReadableException("bad json", (HttpInputMessage) null));

        assertEnvelope(response, HttpStatus.BAD_REQUEST, 400, "请求体格式错误，请检查 JSON 结构");
    }

    @Test
    @DisplayName("路径不存在：404，路径统一带一个前导斜杠")
    void handlesNoResource() {
        ResponseEntity<CommonResponse<Void>> response = handler.handleNoResource(
                new NoResourceFoundException(HttpMethod.GET, "hello", "hello"));

        assertEnvelope(response, HttpStatus.NOT_FOUND, 404, "接口不存在: /hello");
    }

    @Test
    @DisplayName("路径本身已带前导斜杠时不再补一个（整改前 //hello 的 404 消息是双斜杠）")
    void handlesNoResourceWithLeadingSlash() {
        ResponseEntity<CommonResponse<Void>> response = handler.handleNoResource(
                new NoResourceFoundException(HttpMethod.GET, "/hello", "/hello"));

        assertEnvelope(response, HttpStatus.NOT_FOUND, 404, "接口不存在: /hello");
    }

    @Test
    @DisplayName("resourcePath 为 null 时退回根路径 /，不能在处理 404 时再 NPE 成 500")
    void handlesNoResourceWithNullPath() {
        NoResourceFoundException exception = mock(NoResourceFoundException.class);
        when(exception.getResourcePath()).thenReturn(null);

        ResponseEntity<CommonResponse<Void>> response = handler.handleNoResource(exception);

        assertEnvelope(response, HttpStatus.NOT_FOUND, 404, "接口不存在: /");
    }

    @Test
    @DisplayName("路径为空时退回根路径 /")
    void handlesNoResourceWithEmptyPath() {
        ResponseEntity<CommonResponse<Void>> response = handler.handleNoResource(
                new NoResourceFoundException(HttpMethod.GET, "", ""));

        assertEnvelope(response, HttpStatus.NOT_FOUND, 404, "接口不存在: /");
    }

    @Test
    @DisplayName("请求方法不支持：405 并带出 method")
    void handlesMethodNotSupported() {
        ResponseEntity<CommonResponse<Void>> response = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("PUT"));

        assertEnvelope(response, HttpStatus.METHOD_NOT_ALLOWED, 405, "不支持的请求方法: PUT");
    }

    @Test
    @DisplayName("Content-Type 不支持：415，提示用 JSON 提交")
    void handlesMediaTypeNotSupported() {
        ResponseEntity<CommonResponse<Void>> response = handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, java.util.List.of()));

        assertEnvelope(response, HttpStatus.UNSUPPORTED_MEDIA_TYPE, 415, "请用 application/json 提交请求体");
    }

    @Test
    @DisplayName("兜底异常：500，响应体不透出内部异常信息")
    void handlesUnexpectedException() {
        ResponseEntity<CommonResponse<Void>> response =
                handler.handleException(new IllegalStateException("jdbc url 里带密码"));

        assertEnvelope(response, HttpStatus.INTERNAL_SERVER_ERROR, 500, "系统内部错误");
    }
}