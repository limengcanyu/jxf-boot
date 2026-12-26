package org.asura.batch.web;

import java.lang.reflect.Method;
import java.util.List;

import org.asura.batch.exception.ApiException;
import org.asura.batch.exception.ExecutionNotFoundException;
import org.asura.batch.exception.JobLaunchConflictException;
import org.asura.batch.exception.JobNotFoundException;
import org.asura.batch.web.dto.LaunchJobRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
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
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.mock;

/**
 * 统一错误体。
 *
 * <p>这里是"客户端能看见什么"的最后一层：状态码、title、detail 三个字段任何一个改了，
 * 客户端的错误提示就会变样。字段校验失败还要把**每个字段的名字**带进 body——
 * 只回一句"参数错误"，调用方不知道自己错在哪。</p>
 *
 * <p>title 曾经直接取 {@code HttpStatus.getReasonPhrase()}，于是中文 detail 配英文 title
 * （"Not Found" / "Conflict"）；框架自己抛的 404/405/415/406 连 detail 都是英文。
 * 下面的用例把这些出口逐个钉住。</p>
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("业务异常：状态码沿用异常，title 译成中文，detail 原样")
    void apiExceptionKeepsStatusAndDetail() {
        ProblemDetail problem = handler.handleApiException(new JobNotFoundException("nope"));

        assertThat(problem.getStatus()).isEqualTo(404);
        assertThat(problem.getTitle()).isEqualTo("资源不存在");
        assertThat(problem.getDetail()).isEqualTo("job 不存在：nope");
    }

    @Test
    @DisplayName("409：title 是「请求冲突」，不是框架原话 Conflict")
    void conflictTitleIsChinese() {
        ProblemDetail problem = handler.handleApiException(
                new JobLaunchConflictException("importPersonJob", "同参数的运行已完成"));

        assertThat(problem.getStatus()).isEqualTo(409);
        assertThat(problem.getTitle()).isEqualTo("请求冲突");
        assertThat(problem.getDetail()).isEqualTo("job 无法启动：importPersonJob，同参数的运行已完成");
    }

    @Test
    @DisplayName("业务异常里其它 4xx 与 5xx 也有中文兜底 title")
    void otherApiExceptionStatusesFallBackToChinese() {
        ApiException teapot = new ApiException(HttpStatus.I_AM_A_TEAPOT, "x") {
        };
        ApiException unavailable = new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "x") {
        };

        assertThat(handler.handleApiException(teapot).getTitle()).isEqualTo("请求无法完成");
        assertThat(handler.handleApiException(unavailable).getTitle()).isEqualTo("服务端错误");
    }

    @Test
    @DisplayName("执行记录不存在：404 + 中文 title")
    void executionNotFoundIsChinese() {
        ProblemDetail problem = handler.handleApiException(new ExecutionNotFoundException(987654L));

        assertThat(problem.getStatus()).isEqualTo(404);
        assertThat(problem.getTitle()).isEqualTo("资源不存在");
        assertThat(problem.getDetail()).isEqualTo("执行记录不存在：987654");
    }

    @Test
    @DisplayName("非法参数：400，不被兜底成 500")
    void illegalArgumentIsBadRequest() {
        ProblemDetail problem = handler.handleIllegalArgument(new IllegalArgumentException("runId 不合法"));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getTitle()).isEqualTo("请求参数不合法");
        assertThat(problem.getDetail()).isEqualTo("runId 不合法");
    }

    @Test
    @DisplayName("非法参数的 message 为空或是空白时，detail 回落成通用文案")
    void illegalArgumentWithoutMessageFallsBack() {
        assertThat(handler.handleIllegalArgument(new IllegalArgumentException()).getDetail())
                .isEqualTo("请求参数不合法");
        assertThat(handler.handleIllegalArgument(new IllegalArgumentException("   ")).getDetail())
                .isEqualTo("请求参数不合法");
    }

    @Test
    @DisplayName("未知异常：500 且不回显内部消息（避免泄漏堆栈与路径）")
    void unexpectedIsInternalError() {
        ProblemDetail problem = handler.handleUnexpected(new IllegalStateException("SQL: select * from secret"));

        assertThat(problem.getStatus()).isEqualTo(500);
        assertThat(problem.getTitle()).isEqualTo("服务端错误");
        assertThat(problem.getDetail()).isEqualTo("服务内部错误");
        assertThat(problem.getDetail()).doesNotContain("secret");
    }

    @Test
    @DisplayName("字段校验失败：400，且每个出错字段的名字都进 body")
    void fieldErrorsAreExposedByName() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new LaunchJobRequest("r-1"), "request");
        binding.addError(new FieldError("request", "runId", "runId 只能是字母、数字、下划线、短横线，长度 1~64"));
        MethodArgumentNotValidException exception =
                new MethodArgumentNotValidException(launchRequestBodyParameter(), binding);

        ResponseEntity<Object> response = handler.handleMethodArgumentNotValid(exception,
                new HttpHeaders(), HttpStatus.BAD_REQUEST, mock(WebRequest.class));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getTitle()).isEqualTo("参数校验失败");
        assertThat(problem.getDetail()).isEqualTo("请求参数校验失败");
        assertThat(problem.getProperties()).containsEntry("runId", "runId 只能是字母、数字、下划线、短横线，长度 1~64");
    }

    @Test
    @DisplayName("框架 404：中文 title，路径补前导斜杠")
    void frameworkNotFoundIsChinese() {
        ProblemDetail problem = body(handler.handleExceptionInternal(
                new NoResourceFoundException(HttpMethod.GET, "api/nope", "api/nope"),
                null, new HttpHeaders(), HttpStatus.NOT_FOUND, mock(WebRequest.class)));

        assertThat(problem.getTitle()).isEqualTo("资源不存在");
        assertThat(problem.getDetail()).isEqualTo("资源不存在：/api/nope");
    }

    @Test
    @DisplayName("框架 405 / 415 / 406 都译成中文，且不再出现异常原文")
    void otherFrameworkErrorsAreChinese() {
        ProblemDetail methodNotAllowed = body(handler.handleExceptionInternal(
                new HttpRequestMethodNotSupportedException("DELETE"),
                null, new HttpHeaders(), HttpStatus.METHOD_NOT_ALLOWED, mock(WebRequest.class)));
        assertThat(methodNotAllowed.getTitle()).isEqualTo("请求方法不支持");
        assertThat(methodNotAllowed.getDetail()).isEqualTo("请求方法不支持：DELETE");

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
    @DisplayName("路径变量类型不对：报出参数名和原值，而不是 Failed to convert ...")
    void typeMismatchNamesParameterAndValue() throws Exception {
        MethodArgumentTypeMismatchException mismatch = new MethodArgumentTypeMismatchException(
                "abc", Long.class, "executionId", methodParameterOf(), new IllegalArgumentException("abc"));

        ProblemDetail problem = body(handler.handleExceptionInternal(
                mismatch, null, new HttpHeaders(), HttpStatus.BAD_REQUEST, mock(WebRequest.class)));

        assertThat(problem.getTitle()).isEqualTo("请求参数不合法");
        assertThat(problem.getDetail()).isEqualTo("参数 executionId 的值 [abc] 类型不合法");
    }

    @Test
    @DisplayName("路径已带斜杠时不重复加；其它 4xx / 5xx 也有中文兜底")
    void frameworkFallbacksAreChinese() {
        ProblemDetail notFound = body(handler.handleExceptionInternal(
                new NoResourceFoundException(HttpMethod.GET, "/api/x", "/api/x"),
                null, new HttpHeaders(), HttpStatus.NOT_FOUND, mock(WebRequest.class)));
        assertThat(notFound.getDetail()).isEqualTo("资源不存在：/api/x");

        // detail 也要断：兜底文案被换成空串时，前端只会看到一个只有标题、没有原因的 400
        assertThat(body(handler.handleExceptionInternal(new IllegalStateException("x"),
                null, new HttpHeaders(), HttpStatus.BAD_REQUEST, mock(WebRequest.class))).getDetail())
                .isEqualTo("请求未能完成：HTTP 400");
        assertThat(body(handler.handleExceptionInternal(new IllegalStateException("x"),
                null, new HttpHeaders(), HttpStatus.BAD_REQUEST, mock(WebRequest.class))).getTitle())
                .isEqualTo("请求参数不合法");
        assertThat(body(handler.handleExceptionInternal(new IllegalStateException("x"),
                null, new HttpHeaders(), HttpStatus.CONFLICT, mock(WebRequest.class))).getTitle())
                .isEqualTo("请求冲突");
        assertThat(body(handler.handleExceptionInternal(new IllegalStateException("x"),
                null, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, mock(WebRequest.class))).getTitle())
                .isEqualTo("服务端错误");
    }

    @Test
    @DisplayName("坏 JSON：中文文案，没有字段路径就不平铺属性")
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
    @DisplayName("runId 给了对象：报出字段名 runId，而不是只说「请求体读不出来」")
    void unreadableBodyWithFieldName() {
        ProblemDetail problem = body(handler.handleHttpMessageNotReadable(
                new HttpMessageNotReadableException("Failed to read request",
                        readFailure("{\"runId\":{\"a\":1}}", LaunchJobRequest.class), emptyInput()),
                new HttpHeaders(), HttpStatus.BAD_REQUEST, mock(WebRequest.class)));

        assertThat(problem.getProperties()).containsEntry("runId", "字段类型不合法");
    }

    @Test
    @DisplayName("列表元素类型不对：路径带下标，形如 lines[0].unitPriceCents")
    void unreadableBodyWithIndexPath() {
        ProblemDetail nested = body(handler.handleHttpMessageNotReadable(
                new HttpMessageNotReadableException("Failed to read request",
                        readFailure("{\"lines\":[{\"unitPriceCents\":1.5}]}", Items.class), emptyInput()),
                new HttpHeaders(), HttpStatus.BAD_REQUEST, mock(WebRequest.class)));
        assertThat(nested.getProperties()).containsEntry("lines[0].unitPriceCents", "字段类型不合法");

        ProblemDetail element = body(handler.handleHttpMessageNotReadable(
                new HttpMessageNotReadableException("Failed to read request",
                        readFailure("{\"lines\":[1]}", Items.class), emptyInput()),
                new HttpHeaders(), HttpStatus.BAD_REQUEST, mock(WebRequest.class)));
        assertThat(element.getProperties()).containsEntry("lines[0]", "字段类型不合法");
    }

    /** 只为了造出带字段路径的 Jackson 异常而存在，不参与接口契约。 */
    record Items(List<Item> lines) {
    }

    /** 整数字段收 1.5 会失败：需要关掉 ACCEPT_FLOAT_AS_INT 才走类型不匹配。 */
    record Item(int unitPriceCents) {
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

    private static MethodParameter launchRequestBodyParameter() throws NoSuchMethodException {
        Method method = JobController.class.getMethod("launch", String.class, LaunchJobRequest.class);
        return new MethodParameter(method, 1);
    }

    private static MethodParameter methodParameterOf() throws NoSuchMethodException {
        Method method = JobController.class.getMethod("execution", long.class);
        return new MethodParameter(method, 0);
    }
}