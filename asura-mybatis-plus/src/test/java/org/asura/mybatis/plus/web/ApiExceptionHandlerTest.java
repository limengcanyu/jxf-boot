package org.asura.mybatis.plus.web;

import org.asura.mybatis.plus.exception.BadRequestException;
import org.asura.mybatis.plus.exception.ConflictException;
import org.asura.mybatis.plus.exception.UserNotFoundException;
import org.asura.mybatis.plus.web.dto.CreateUserRequest;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.context.request.ServletWebRequest;

import java.lang.reflect.Method;
import java.util.List;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 错误响应契约（RFC 9457）。
 * <p>
 * 这里最值得守的是"没有 Exception 兜底"：多一个 {@code @ExceptionHandler(Exception.class)}
 * 就会把 405/415 变成 500，并把内部异常原文回给调用方。所以下面专门断言
 * 父类处理链上的 400/405 仍然按原状态码输出。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void notFoundMapsTo404WithMessageAsDetail() {
        ProblemDetail problem = handler.handleNotFound(new UserNotFoundException(42L));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("资源不存在");
        assertThat(problem.getDetail()).contains("42");
    }

    @Test
    void conflictMapsTo409() {
        ProblemDetail problem = handler.handleConflict(new ConflictException("用户已处于禁用状态"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("当前状态不允许该操作");
        assertThat(problem.getDetail()).isEqualTo("用户已处于禁用状态");
    }

    @Test
    void badRequestMapsTo400() {
        ProblemDetail problem = handler.handleBadRequest(new BadRequestException("年龄应在 1~150 之间"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getTitle()).isEqualTo("请求不合法");
    }

    @Test
    void validationErrorsAreFlattenedIntoErrorsArray() throws Exception {
        Method method = String.class.getDeclaredMethod("length");
        MethodParameter parameter = new MethodParameter(method, -1);
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(
                new CreateUserRequest("m", 0, "bad"), "request");
        binding.rejectValue("username", "Pattern", "用户名需为 3~32 位字母、数字或下划线");

        ResponseEntity<Object> response = handler.handleMethodArgumentNotValid(
                new MethodArgumentNotValidException(parameter, binding),
                new HttpHeaders(), HttpStatus.BAD_REQUEST, webRequest());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail body = (ProblemDetail) response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getTitle()).isEqualTo("参数校验失败");
        assertThat(body.getProperties()).containsKey("errors");
        assertThat(body.getProperties().get("errors").toString()).contains("username: 用户名需为");
    }

    @Test
    void unreadableBodyKeepsOriginalStatus() {
        ResponseEntity<Object> response = handler.handleHttpMessageNotReadable(
                new HttpMessageNotReadableException("bad json", null, null) {
                },
                new HttpHeaders(), HttpStatus.BAD_REQUEST, webRequest());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail body = (ProblemDetail) response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getTitle()).isEqualTo("请求体格式错误");
    }


    @Test
    void dataIntegrityViolationBecomes400AndNeverLeaksSql() {
        ProblemDetail problem = handler.handleDataIntegrity(new DataIntegrityViolationException(
                "### Error updating database. Cause: Data too long for column 'detail' at row 1; "
                        + "INSERT INTO t_address (id, user_id, receiver, phone, detail) VALUES (?,?,?,?,?)"));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getTitle()).isEqualTo("字段值不合法");
        assertThat(problem.getDetail())
                .doesNotContain("INSERT")
                .doesNotContain("t_address")
                .doesNotContain("column 'detail'")
                .doesNotContain("###");
    }

    @Test
    void otherDataAccessFailuresBecome500WithoutSql() {
        ProblemDetail problem = handler.handleDataAccess(new DataAccessResourceFailureException("Connection refused to 127.0.0.1:3306"));

        assertThat(problem.getStatus()).isEqualTo(500);
        assertThat(problem.getTitle()).isEqualTo("服务内部错误");
        assertThat(problem.getDetail()).isEqualTo("数据访问失败，请稍后重试");
    }

    @Test
    void typeMismatchNamesTheParameter() {
        ProblemDetail problem = handler.handleTypeMismatch(new MethodArgumentTypeMismatchException(
                "abc", Long.class, "id", null, new NumberFormatException("For input string: \"abc\"")));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getTitle()).isEqualTo("请求参数格式错误");
        assertThat(problem.getDetail()).contains("id").contains("abc");
        assertThat(problem.getProperties()).containsEntry("field", "id");
    }

    @Test
    void frameworkExitsAreChinese() {
        var notFound = internal(new NoResourceFoundException(HttpMethod.GET, "/api/nope", "api/nope"),
                HttpStatus.NOT_FOUND);
        assertThat(((ProblemDetail) notFound.getBody()).getTitle()).isEqualTo("接口不存在");
        assertThat(((ProblemDetail) notFound.getBody()).getDetail()).isEqualTo("接口不存在：/api/nope");

        var methodNotAllowed = internal(new HttpRequestMethodNotSupportedException("DELETE", List.of("POST")),
                HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(((ProblemDetail) methodNotAllowed.getBody()).getTitle()).isEqualTo("请求方法不支持");
        assertThat(((ProblemDetail) methodNotAllowed.getBody()).getDetail())
                .contains("DELETE").contains("POST");

        var unsupported = internal(new HttpMediaTypeNotSupportedException(
                MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)), HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(((ProblemDetail) unsupported.getBody()).getTitle()).isEqualTo("不支持的请求类型");

        var notAcceptable = internal(new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_JSON)),
                HttpStatus.NOT_ACCEPTABLE);
        assertThat(((ProblemDetail) notAcceptable.getBody()).getTitle()).isEqualTo("不支持的响应类型");
        assertThat(notAcceptable.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);

        var fallback = internal(new IllegalStateException("x"), HttpStatus.BAD_REQUEST);
        assertThat(((ProblemDetail) fallback.getBody()).getTitle()).isEqualTo("请求不合法");
    }

    @Test
    void unknownFieldIsNamed() {
        var mapper = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        Throwable cause = catchJackson(() -> mapper.readValue(
                "{\"username\":\"kate\",\"age\":22,\"mail\":\"kate@example.com\"}", CreateUserRequest.class));

        ResponseEntity<Object> response = handler.handleHttpMessageNotReadable(
                new HttpMessageNotReadableException("bad", cause, null),
                new HttpHeaders(), HttpStatus.BAD_REQUEST, webRequest());

        ProblemDetail body = (ProblemDetail) response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getDetail()).contains("未知字段").contains("mail");
        assertThat(body.getProperties()).containsEntry("field", "mail");
    }

    @Test
    void methodNotSupportedWithoutAllowedSetSaysNone() {
        var response = internal(new HttpRequestMethodNotSupportedException("DELETE"), HttpStatus.METHOD_NOT_ALLOWED);

        assertThat(((ProblemDetail) response.getBody()).getDetail()).isEqualTo("该接口不支持 DELETE 方法，可用方法：无");
    }

    @Test
    void serverSideFallbackIsChineseToo() {
        var response = internal(new IllegalStateException("boom"), HttpStatus.INTERNAL_SERVER_ERROR);
        ProblemDetail body = (ProblemDetail) response.getBody();

        assertThat(body).isNotNull();
        assertThat(body.getTitle()).isEqualTo("服务内部错误");
        assertThat(body.getDetail()).isEqualTo("服务处理请求时发生内部错误");
    }

    @Test
    void typeMismatchInsideBodyPointsToField() {
        var mapper = JsonMapper.builder().build();
        Throwable cause = catchJackson(() -> mapper.readValue(
                "{\"username\":\"kate\",\"age\":\"abc\"}", CreateUserRequest.class));

        ProblemDetail body = (ProblemDetail) handler.handleHttpMessageNotReadable(
                new HttpMessageNotReadableException("bad", cause, null),
                new HttpHeaders(), HttpStatus.BAD_REQUEST, webRequest()).getBody();

        assertThat(body).isNotNull();
        assertThat(body.getDetail()).isEqualTo("请求体无法解析：字段 age 的类型不匹配或格式有误");
        assertThat(body.getProperties()).containsEntry("field", "age");
    }

    /** 连字段名都取不到时也要给一句能看的兜底说明，不能是空字符串。 */
    @Test
    void unreadableBodyWithoutFieldFallsBackToTheGenericSentence() {
        assertThat(ApiExceptionHandler.readableDetail(new IllegalArgumentException("boom"), ""))
                .isEqualTo("请求体无法解析，请检查 JSON 格式与字段类型");
    }

    /** 框架异常自带的响应头（405 的 Allow 等）必须原样带给客户端。 */
    @Test
    void frameworkHeadersArePassedThrough() {
        HttpHeaders headers = new HttpHeaders();
        headers.setAllow(java.util.Set.of(HttpMethod.POST));

        ResponseEntity<Object> response = handler.handleExceptionInternal(
                new HttpRequestMethodNotSupportedException("DELETE", List.of("POST")),
                null, headers, HttpStatus.METHOD_NOT_ALLOWED, webRequest());

        assertThat(response.getHeaders().getAllow()).containsExactly(HttpMethod.POST);
    }

    @Test
    void nestedArrayPathIsRenderedWithIndex() {
        var mapper = JsonMapper.builder().build();
        Throwable cause = catchJackson(() -> mapper.readValue(
                "{\"items\":[{\"qty\":\"x\"}]}", Basket.class));

        assertThat(ApiExceptionHandler.fieldPathOf(cause)).isEqualTo("items[0].qty");
    }

    @Test
    void rootReferenceWithoutNameOrIndexLeavesPathEmpty() {
        tools.jackson.core.JacksonException.Reference reference =
                org.mockito.Mockito.mock(tools.jackson.core.JacksonException.Reference.class);
        org.mockito.Mockito.when(reference.getPropertyName()).thenReturn(null);
        org.mockito.Mockito.when(reference.getIndex()).thenReturn(-1);
        tools.jackson.databind.DatabindException cause =
                org.mockito.Mockito.mock(tools.jackson.databind.DatabindException.class);
        org.mockito.Mockito.when(cause.getPath()).thenReturn(List.of(reference));

        assertThat(ApiExceptionHandler.fieldPathOf(cause)).isEmpty();
    }

    record Basket(List<Item> items) {
    }

    record Item(int qty) {
    }

    private ResponseEntity<Object> internal(Exception ex, org.springframework.http.HttpStatusCode status) {
        return handler.handleExceptionInternal(ex, null, new HttpHeaders(), status, webRequest());
    }

    private static Throwable catchJackson(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException ex) {
            return ex;
        }
        throw new AssertionError("期望 Jackson 抛异常");
    }

    private static ServletWebRequest webRequest() {
        return new ServletWebRequest(new org.springframework.mock.web.MockHttpServletRequest());
    }
}