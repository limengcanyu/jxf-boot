package org.asura.database.web;

import java.lang.reflect.Method;
import java.sql.SQLException;
import java.util.List;

import org.asura.database.exception.ApiException;
import org.asura.database.exception.ConflictException;
import org.asura.database.exception.ResourceNotFoundException;
import org.asura.database.web.dto.CreateUserRequest;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.mock;

/**
 * 异常到 ProblemDetail 的映射：业务异常保留文案，未预期异常不外泄细节。
 *
 * <p>数据完整性错误分两条路：唯一键冲突是"资源已存在"（409），其它完整性错误是"给的值不合规"（400）。
 * 合成一条的后果是 31 个字符的姓名被回成"请检查唯一字段"，提示直接把调用方引到错误的方向。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void apiExceptionKeepsStatusAndDetail() {
        ProblemDetail problem = handler.handleApiException(new ResourceNotFoundException("用户不存在：7"));

        assertThat(problem.getStatus()).isEqualTo(404);
        assertThat(problem.getDetail()).isEqualTo("用户不存在：7");
        assertThat(problem.getTitle()).isEqualTo("资源不存在");
    }

    @Test
    void conflictIsAlsoAnApiException() {
        ProblemDetail problem = handler.handleApiException(new ConflictException("邮箱已存在"));

        assertThat(problem.getStatus()).isEqualTo(409);
        assertThat(problem.getTitle()).isEqualTo("数据冲突");
    }

    @Test
    void otherApiExceptionStatusesFallBackToChinese() {
        ApiException teapot = new ApiException(HttpStatus.I_AM_A_TEAPOT, "x") {
        };
        ApiException unavailable = new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "x") {
        };

        assertThat(handler.handleApiException(teapot).getTitle()).isEqualTo("请求无法完成");
        assertThat(handler.handleApiException(unavailable).getTitle()).isEqualTo("服务端错误");
    }

    @Test
    void uniqueConstraintViolationBecomes409() {
        ProblemDetail problem = handler.handleDuplicateKey(new DuplicateKeyException("insert failed",
                new SQLException("Duplicate entry 'a@b.com' for key 'sys_user.uk_sys_user_email'")));

        assertThat(problem.getStatus()).isEqualTo(409);
        assertThat(problem.getTitle()).isEqualTo("数据冲突");
        assertThat(problem.getDetail()).contains("email");
    }

    @Test
    void otherIntegrityViolationBecomes400WithoutLeakingSql() {
        ProblemDetail problem = handler.handleDataIntegrityViolation(new DataIntegrityViolationException(
                "insert failed", new SQLException("Data too long for column 'name' at row 1")));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getTitle()).isEqualTo("请求参数不合法");
        assertThat(problem.getDetail()).contains("name", "30");
        assertThat(problem.getDetail()).doesNotContain("Data too long");
    }

    @Test
    void illegalArgumentBecomes400() {
        ProblemDetail problem = handler.handleIllegalArgument(new IllegalArgumentException("年龄不合法"));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getTitle()).isEqualTo("请求参数不合法");
        assertThat(problem.getDetail()).isEqualTo("年龄不合法");
    }

    @Test
    void illegalArgumentWithoutMessageFallsBack() {
        assertThat(handler.handleIllegalArgument(new IllegalArgumentException()).getDetail())
                .isEqualTo("请求参数不合法");
        assertThat(handler.handleIllegalArgument(new IllegalArgumentException("   ")).getDetail())
                .isEqualTo("请求参数不合法");
    }

    @Test
    void unexpectedExceptionIsMaskedAs500() {
        ProblemDetail problem = handler.handleUnexpected(new IllegalStateException("连接池耗尽"));

        assertThat(problem.getStatus()).isEqualTo(500);
        assertThat(problem.getTitle()).isEqualTo("服务端错误");
        assertThat(problem.getDetail()).isEqualTo("服务内部错误");
        assertThat(problem.getDetail()).doesNotContain("连接池");
    }

    @Test
    void frameworkNotFoundIsChinese() {
        ProblemDetail problem = body(handler.handleExceptionInternal(
                new NoResourceFoundException(HttpMethod.GET, "api/nope", "api/nope"),
                null, new HttpHeaders(), HttpStatus.NOT_FOUND, mock(WebRequest.class)));

        assertThat(problem.getTitle()).isEqualTo("资源不存在");
        assertThat(problem.getDetail()).isEqualTo("资源不存在：/api/nope");
    }

    @Test
    void otherFrameworkErrorsAreChinese() {
        ProblemDetail methodNotAllowed = body(handler.handleExceptionInternal(
                new HttpRequestMethodNotSupportedException("PATCH"),
                null, new HttpHeaders(), HttpStatus.METHOD_NOT_ALLOWED, mock(WebRequest.class)));
        assertThat(methodNotAllowed.getTitle()).isEqualTo("请求方法不支持");
        assertThat(methodNotAllowed.getDetail()).isEqualTo("请求方法不支持：PATCH");

        ProblemDetail unsupported = body(handler.handleExceptionInternal(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.<MediaType>of()),
                null, new HttpHeaders(), HttpStatus.UNSUPPORTED_MEDIA_TYPE, mock(WebRequest.class)));
        assertThat(unsupported.getTitle()).isEqualTo("Content-Type 不支持");
        assertThat(unsupported.getDetail()).contains("text/plain");

        ProblemDetail notAcceptable = body(handler.handleExceptionInternal(
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_JSON)),
                null, new HttpHeaders(), HttpStatus.NOT_ACCEPTABLE, mock(WebRequest.class)));
        assertThat(notAcceptable.getTitle()).isEqualTo("无法满足 Accept");
        assertThat(notAcceptable.getDetail()).contains("application/json");
    }

    @Test
    void typeMismatchNamesParameterAndValue() throws Exception {
        MethodArgumentTypeMismatchException mismatch = new MethodArgumentTypeMismatchException(
                "abc", Long.class, "id", methodParameterOf(), new IllegalArgumentException("abc"));

        ProblemDetail problem = body(handler.handleExceptionInternal(
                mismatch, null, new HttpHeaders(), HttpStatus.BAD_REQUEST, mock(WebRequest.class)));

        assertThat(problem.getTitle()).isEqualTo("请求参数不合法");
        assertThat(problem.getDetail()).isEqualTo("参数 id 的值 [abc] 类型不合法");
    }

    @Test
    void frameworkFallbacksAreChinese() {
        ProblemDetail notFound = body(handler.handleExceptionInternal(
                new NoResourceFoundException(HttpMethod.GET, "/api/x", "/api/x"),
                null, new HttpHeaders(), HttpStatus.NOT_FOUND, mock(WebRequest.class)));
        assertThat(notFound.getDetail()).isEqualTo("资源不存在：/api/x");

        ProblemDetail badRequest = body(handler.handleExceptionInternal(new IllegalStateException("x"),
                null, new HttpHeaders(), HttpStatus.BAD_REQUEST, mock(WebRequest.class)));
        assertThat(badRequest.getTitle()).isEqualTo("请求参数不合法");
        assertThat(badRequest.getDetail()).isEqualTo("请求未能完成：HTTP 400");
        assertThat(body(handler.handleExceptionInternal(new IllegalStateException("x"),
                null, new HttpHeaders(), HttpStatus.CONFLICT, mock(WebRequest.class))).getTitle())
                .isEqualTo("数据冲突");
        assertThat(body(handler.handleExceptionInternal(new IllegalStateException("x"),
                null, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, mock(WebRequest.class))).getTitle())
                .isEqualTo("服务端错误");
    }

    @Test
    void unreadableBodyWithoutPath() {
        ProblemDetail problem = body(handler.handleHttpMessageNotReadable(
                new HttpMessageNotReadableException("Failed to read request", new IllegalStateException("boom"),
                        emptyInput()),
                new HttpHeaders(), HttpStatus.BAD_REQUEST, mock(WebRequest.class)));

        assertThat(problem.getTitle()).isEqualTo("请求体格式错误");
        assertThat(problem.getDetail()).isEqualTo("请求体无法解析，请检查 JSON 格式与字段类型");
        assertThat(problem.getProperties()).isNullOrEmpty();
    }

    @Test
    void unreadableBodyWithFieldName() {
        ProblemDetail problem = body(handler.handleHttpMessageNotReadable(
                new HttpMessageNotReadableException("Failed to read request",
                        readFailure("{\"name\":{\"a\":1}}", CreateUserRequest.class), emptyInput()),
                new HttpHeaders(), HttpStatus.BAD_REQUEST, mock(WebRequest.class)));

        assertThat(problem.getProperties()).containsEntry("name", "字段类型不合法");
    }

    @Test
    void unreadableBodyWithIndexPath() {
        ProblemDetail nested = body(handler.handleHttpMessageNotReadable(
                new HttpMessageNotReadableException("Failed to read request",
                        readFailure("{\"lines\":[{\"age\":1.5}]}", Items.class), emptyInput()),
                new HttpHeaders(), HttpStatus.BAD_REQUEST, mock(WebRequest.class)));
        assertThat(nested.getProperties()).containsEntry("lines[0].age", "字段类型不合法");

        ProblemDetail element = body(handler.handleHttpMessageNotReadable(
                new HttpMessageNotReadableException("Failed to read request",
                        readFailure("{\"lines\":[1]}", Items.class), emptyInput()),
                new HttpHeaders(), HttpStatus.BAD_REQUEST, mock(WebRequest.class)));
        assertThat(element.getProperties()).containsEntry("lines[0]", "字段类型不合法");
    }

    /** 只为造出带下标路径的 Jackson 异常，不参与接口契约。 */
    record Items(List<Item> lines) {
    }

    /** 整数字段收 1.5 会失败：需要关掉 ACCEPT_FLOAT_AS_INT 才走类型不匹配。 */
    record Item(int age) {
    }

    private static Throwable readFailure(String json, Class<?> type) {
        JsonMapper strict = JsonMapper.builder()
                .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .build();
        Throwable cause = catchThrowable(() -> strict.readValue(json, type));
        assertThat(cause).isNotNull();
        return cause;
    }

    private static ProblemDetail body(ResponseEntity<Object> response) {
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem).isNotNull();
        return problem;
    }

    private static HttpInputMessage emptyInput() {
        return new HttpInputMessage() {
            @Override
            public java.io.InputStream getBody() {
                return java.io.InputStream.nullInputStream();
            }

            @Override
            public HttpHeaders getHeaders() {
                return new HttpHeaders();
            }
        };
    }

    private static MethodParameter methodParameterOf() throws NoSuchMethodException {
        Method method = UserController.class.getMethod("get", Long.class);
        return new MethodParameter(method, 0);
    }
}