package org.asura.knife4j.exception;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.List;

import org.asura.knife4j.dto.ApiResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.HttpInputMessage;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 统一异常出口，纯单元（不起 Spring）。
 *
 * <p>每条用例都同时断言"HTTP 状态"和"信封里的 code"：两者分别由 {@code ResponseEntity.status}
 * 与 {@code ApiResult.fail} 写入，改一处忘另一处时，前端拿到的状态码和业务码会互相矛盾。
 *
 * <p>Spring 的异常对象都能直接 new：{@code MethodArgumentNotValidException} 用
 * {@code BeanPropertyBindingResult} + 手搓 {@code FieldError} + {@code MethodParameter} 组装，
 * 比在 MockMvc 里发一次请求快两个数量级，也更容易断言多字段与空字段场景。
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    private static Method oneParameterMethod() throws NoSuchMethodException {
        // 借一个有 1 个参数的方法来构造 MethodParameter，参数下标 0 才合法
        return String.class.getMethod("equals", Object.class);
    }

    private static MethodArgumentNotValidException invalid(String field, String message) throws Exception {
        BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "request");
        bindingResult.addError(new FieldError("request", field, message));
        return new MethodArgumentNotValidException(
                new MethodParameter(oneParameterMethod(), 0), bindingResult);
    }

    private static void assertEnvelope(ResponseEntity<ApiResult<Void>> response,
                                       HttpStatus status, int code, String message) {
        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().isSuccess()).isFalse();
        assertThat(response.getBody().getCode()).isEqualTo(code);
        assertThat(response.getBody().getMessage()).isEqualTo(message);
    }

    @Test
    @DisplayName("业务异常：状态码取自异常自身，code 与状态码一致")
    void handlesBusinessException() {
        ResponseEntity<ApiResult<Void>> response =
                handler.handleBusiness(BusinessException.notFound("人员不存在"));

        assertEnvelope(response, HttpStatus.NOT_FOUND, 404, "人员不存在");
    }

    @Test
    @DisplayName("校验失败：单字段时拼成「字段 提示」")
    void handlesValidationError() throws Exception {
        ResponseEntity<ApiResult<Void>> response = handler.handleInvalid(invalid("tel", "不能为空"));

        assertEnvelope(response, HttpStatus.BAD_REQUEST, 400, "tel 不能为空");
    }

    @Test
    @DisplayName("校验失败：多个字段都错时全部列出，不只报第一个")
    void handlesValidationErrorWithMultipleFields() throws Exception {
        BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "request");
        bindingResult.addError(new FieldError("request", "tel", "不能为空"));
        bindingResult.addError(new FieldError("request", "name", "不能为空"));
        MethodArgumentNotValidException exception = new MethodArgumentNotValidException(
                new MethodParameter(oneParameterMethod(), 0), bindingResult);

        ResponseEntity<ApiResult<Void>> response = handler.handleInvalid(exception);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        // 顺序由 BindingResult 决定，不钉死拼接顺序，只要求两个字段都在、且用中文分号分隔
        assertThat(response.getBody().getMessage())
                .contains("tel 不能为空")
                .contains("name 不能为空")
                .contains("；");
    }

    @Test
    @DisplayName("校验失败但没有字段错误（类级约束）：兜底文案「请求参数不合法」")
    void handlesValidationErrorWithoutFieldErrors() throws Exception {
        MethodArgumentNotValidException exception = new MethodArgumentNotValidException(
                new MethodParameter(oneParameterMethod(), 0),
                new BeanPropertyBindingResult(new Object(), "request"));

        ResponseEntity<ApiResult<Void>> response = handler.handleInvalid(exception);

        assertEnvelope(response, HttpStatus.BAD_REQUEST, 400, "请求参数不合法");
    }

    @Test
    @DisplayName("请求体读不出来：400「请求体格式不正确」，不暴露解析细节")
    void handlesUnreadableBody() {
        // 该异常没有单参构造器：消息与 HttpInputMessage 必须成对给，这里只关心出口行为，输入给 null
        ResponseEntity<ApiResult<Void>> response = handler.handleUnreadable(
                new HttpMessageNotReadableException("bad json", (HttpInputMessage) null));

        assertEnvelope(response, HttpStatus.BAD_REQUEST, 400, "请求体格式不正确");
    }

    @Test
    @DisplayName("路径不存在：404 并带上请求的资源路径")
    void handlesNoResource() {
        // 第三个参数是 resourcePath，真实请求下不带前导斜杠（Spring 用去掉斜杠的路径去查静态资源）
        NoResourceFoundException exception =
                new NoResourceFoundException(HttpMethod.GET, "/api/not-exists", "api/not-exists");

        ResponseEntity<ApiResult<Void>> response = handler.handleNoResource(exception);

        // getResourcePath() 不带前导斜杠，文案里要补回去，调用方才能直接照着改
        assertEnvelope(response, HttpStatus.NOT_FOUND, 404, "接口不存在: /api/not-exists");
        assertThat(exception.getResourcePath()).isEqualTo("api/not-exists");
    }

    @Test
    @DisplayName("方法不支持：405 并带上被拒的 method")
    void handlesUnsupportedMethod() {
        ResponseEntity<ApiResult<Void>> response =
                handler.handleMethod(new HttpRequestMethodNotSupportedException("PATCH"));

        assertEnvelope(response, HttpStatus.METHOD_NOT_ALLOWED, 405, "不支持 PATCH 方法");
    }

    @Test
    @DisplayName("内容类型不支持：415 并带上收到的 Content-Type")
    void handlesUnsupportedMediaType() {
        HttpMediaTypeNotSupportedException exception =
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON));

        ResponseEntity<ApiResult<Void>> response = handler.handleMediaType(exception);

        assertEnvelope(response, HttpStatus.UNSUPPORTED_MEDIA_TYPE, 415,
                "不支持的内容类型: " + exception.getContentType());
    }

    @Test
    @DisplayName("兜底异常：500，响应体不透出内部异常信息")
    void handlesUnexpectedException() {
        ResponseEntity<ApiResult<Void>> response =
                handler.handleOther(new IllegalStateException("数据库密码是 xxx"));

        assertEnvelope(response, HttpStatus.INTERNAL_SERVER_ERROR, 500, "服务器内部错误");
    }

    @Test
    @DisplayName("参数类型对不上：400，消息里带参数名、原值和期望类型")
    void typeMismatchIsBadRequest() throws Exception {
        MethodArgumentTypeMismatchException exception = new MethodArgumentTypeMismatchException(
                "abc", Integer.class, "page", new MethodParameter(oneParameterMethod(), 0), null);

        assertEnvelope(handler.handleTypeMismatch(exception), HttpStatus.BAD_REQUEST, 400,
                "参数 page 的值 [abc] 类型不合法，期望类型 Integer");
    }

    @Test
    @DisplayName("拿不到期望类型时只说不合法，不拼出「合法的 null」")
    void typeMismatchWithoutRequiredType() throws Exception {
        MethodArgumentTypeMismatchException exception = new MethodArgumentTypeMismatchException(
                "abc", null, "page", new MethodParameter(oneParameterMethod(), 0), null);

        assertEnvelope(handler.handleTypeMismatch(exception), HttpStatus.BAD_REQUEST, 400,
                "参数 page 的值 [abc] 类型不合法");
    }

    @Test
    @DisplayName("必填请求头没传：400 并带上头名，而不是 500")
    void missingHeaderIsBadRequest() throws Exception {
        MissingRequestHeaderException exception =
                new MissingRequestHeaderException("X-Client-Id", new MethodParameter(oneParameterMethod(), 0));

        assertEnvelope(handler.handleMissingHeader(exception), HttpStatus.BAD_REQUEST, 400,
                "缺少请求头: X-Client-Id");
    }

    @Test
    @DisplayName("Accept 满足不了：406，且响应体是 JSON 信封而不是空体")
    void notAcceptableCarriesJsonBody() {
        HttpMediaTypeNotAcceptableException exception =
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.TEXT_PLAIN));

        ResponseEntity<ApiResult<Void>> response = handler.handleNotAcceptable(exception);

        assertEnvelope(response, HttpStatus.NOT_ACCEPTABLE, 406,
                "Accept 无法满足：该路径只提供 application/json");
        // 不显式写 Content-Type 时，Spring 会拿 Accept 再协商一次错误响应本身，结果是空体
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
    }

    @Test
    @DisplayName("必填参数没传：400，而不是 500")
    void missingParameterIsBadRequest() {
        MissingServletRequestParameterException exception =
                new MissingServletRequestParameterException("keyword", "String");

        assertEnvelope(handler.handleMissingParameter(exception), HttpStatus.BAD_REQUEST, 400,
                "缺少必填参数: keyword");
    }

    @Test
    @DisplayName("resourcePath 已经带前导斜杠时不再重复加一个")
    void noResourceDoesNotDoubleSlash() {
        NoResourceFoundException exception =
                new NoResourceFoundException(HttpMethod.GET, "/api/x", "/api/x");

        assertEnvelope(handler.handleNoResource(exception), HttpStatus.NOT_FOUND, 404,
                "接口不存在: /api/x");
    }
}
