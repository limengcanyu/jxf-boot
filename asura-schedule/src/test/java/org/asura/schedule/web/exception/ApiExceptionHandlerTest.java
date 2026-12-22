package org.asura.schedule.web.exception;

import org.asura.schedule.domain.SettlementStatus;
import org.asura.schedule.exception.JobNotRegisteredException;
import org.asura.schedule.exception.JobNotScheduledException;
import org.asura.schedule.web.SettlementController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 异常翻译：业务异常 → 404/409 ProblemDetail，标题与 detail 都要能直接给前端看。
 *
 * <p>另一半同样重要：框架抛的 404/405/406/415 与参数类型不匹配，标题与 detail 也必须是中文，
 * 且不许把 {@code No static resource ...} 这类内部说法端出去。父类（Boot 直接注册的那个）
 * 在这几条上给的是英文标题，所以必须覆写并用单测钉住。
 */
class ApiExceptionHandlerTest {

    @Test
    @DisplayName("JobNotRegisteredException 翻成 404")
    void translatesMissingJob() {
        ProblemDetail problem = new ApiExceptionHandler().handleJobNotRegistered(new JobNotRegisteredException("ghost"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("任务不存在");
        assertThat(problem.getDetail()).isEqualTo("任务未注册：ghost");
    }

    @Test
    @DisplayName("JobNotScheduledException 翻成 409：任务在、只是没上闹钟，不能报 404")
    void translatesUnscheduledJob() {
        ProblemDetail problem = new ApiExceptionHandler()
                .handleJobNotScheduled(new JobNotScheduledException("settlementJob"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("任务未挂 cron 触发器");
        assertThat(problem.getDetail()).isEqualTo("任务未挂 cron 触发器：settlementJob");
    }

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    private final WebRequest request = new ServletWebRequest(new MockHttpServletRequest());

    @Test
    @DisplayName("路径不存在：404 + 中文标题，detail 指到具体路径，不带 No static resource")
    void translatesMissingPath() {
        ResponseEntity<Object> response = handler.handleNoResourceFoundException(
                new NoResourceFoundException(HttpMethod.GET, "No static resource api/nope", "/api/nope"),
                new HttpHeaders(), HttpStatus.NOT_FOUND, request);

        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(problem.getTitle()).isEqualTo("资源不存在");
        assertThat(problem.getDetail()).isEqualTo("资源不存在：/api/nope");
    }

    @Test
    @DisplayName("路径不存在：裸路径补斜杠；拿不到路径时写「该路径」")
    void missingPathWithoutSlashOrPath() {
        ProblemDetail bare = (ProblemDetail) handler.handleNoResourceFoundException(
                new NoResourceFoundException(HttpMethod.GET, "No static resource", "api/nope"),
                new HttpHeaders(), HttpStatus.NOT_FOUND, request).getBody();
        assertThat(bare.getDetail()).isEqualTo("资源不存在：/api/nope");

        NoResourceFoundException broken = mock(NoResourceFoundException.class);
        assertThat(((ProblemDetail) handler.handleNoResourceFoundException(broken, new HttpHeaders(),
                HttpStatus.NOT_FOUND, request).getBody()).getDetail()).isEqualTo("资源不存在：该路径");

        when(broken.getResourcePath()).thenReturn("  ");
        assertThat(((ProblemDetail) handler.handleNoResourceFoundException(broken, new HttpHeaders(),
                HttpStatus.NOT_FOUND, request).getBody()).getDetail()).isEqualTo("资源不存在：该路径");
    }

    @Test
    @DisplayName("动词不对：405 + 中文标题，detail 说清收到什么、支持哪些")
    void translatesWrongMethod() {
        ProblemDetail problem = (ProblemDetail) handler.handleHttpRequestMethodNotSupported(
                new HttpRequestMethodNotSupportedException("DELETE", List.of("GET", "POST")),
                new HttpHeaders(), HttpStatus.METHOD_NOT_ALLOWED, request).getBody();

        assertThat(problem.getTitle()).isEqualTo("请求方法不支持");
        assertThat(problem.getDetail()).isEqualTo("请求方法不支持：DELETE，该路径支持：GET, POST");
    }

    @Test
    @DisplayName("动词不对：支持列表为 null 或空时写「未知」")
    void wrongMethodWithoutSupportedList() {
        HttpRequestMethodNotSupportedException noList = mock(HttpRequestMethodNotSupportedException.class);
        when(noList.getMethod()).thenReturn("PATCH");

        // Mockito 对集合默认返回空集，必须显式给 null 才测得到"拿不到"那条分支
        when(noList.getSupportedHttpMethods()).thenReturn(null);
        assertThat(((ProblemDetail) handler.handleHttpRequestMethodNotSupported(noList, new HttpHeaders(),
                HttpStatus.METHOD_NOT_ALLOWED, request).getBody()).getDetail())
                .isEqualTo("请求方法不支持：PATCH，该路径支持：未知");

        when(noList.getSupportedHttpMethods()).thenReturn(Set.of());
        assertThat(((ProblemDetail) handler.handleHttpRequestMethodNotSupported(noList, new HttpHeaders(),
                HttpStatus.METHOD_NOT_ALLOWED, request).getBody()).getDetail())
                .isEqualTo("请求方法不支持：PATCH，该路径支持：未知");
    }

    @Test
    @DisplayName("Content-Type 不接受：415 + 中文标题，说清收到什么、接受什么")
    void translatesUnsupportedMediaType() {
        ProblemDetail problem = (ProblemDetail) handler.handleHttpMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)),
                new HttpHeaders(), HttpStatus.UNSUPPORTED_MEDIA_TYPE, request).getBody();

        assertThat(problem.getTitle()).isEqualTo("Content-Type 不支持");
        assertThat(problem.getDetail()).isEqualTo("Content-Type 不支持：text/plain，该路径支持：[application/json]");

        ProblemDetail nothingKnown = (ProblemDetail) handler.handleHttpMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException("x"), new HttpHeaders(),
                HttpStatus.UNSUPPORTED_MEDIA_TYPE, request).getBody();
        assertThat(nothingKnown.getDetail()).isEqualTo("Content-Type 不支持：null，该路径支持：未知");
    }

    @Test
    @DisplayName("Accept 满足不了：406 + 中文标题，说清该路径只提供什么")
    void translatesNotAcceptable() {
        ProblemDetail problem = (ProblemDetail) handler.handleHttpMediaTypeNotAcceptable(
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_JSON)),
                new HttpHeaders(), HttpStatus.NOT_ACCEPTABLE, request).getBody();

        assertThat(problem.getTitle()).isEqualTo("无法满足 Accept");
        assertThat(problem.getDetail()).isEqualTo("Accept 无法满足：该路径只提供 [application/json]");

        ProblemDetail nothingKnown = (ProblemDetail) handler.handleHttpMediaTypeNotAcceptable(
                new HttpMediaTypeNotAcceptableException("x"), new HttpHeaders(),
                HttpStatus.NOT_ACCEPTABLE, request).getBody();
        assertThat(nothingKnown.getDetail()).isEqualTo("Accept 无法满足：该路径只提供 未知");
    }

    @Test
    @DisplayName("枚举参数取值不合法：把合法取值列出来，而不是只说 Failed to convert")
    void translatesEnumMismatch() throws Exception {
        ProblemDetail problem = handler.handleTypeMismatch(mismatch("bogus", SettlementStatus.class, "status"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getTitle()).isEqualTo("参数取值不合法");
        assertThat(problem.getDetail())
                .isEqualTo("参数 status 的取值不合法：bogus，只接受：PENDING, DONE, FAILED, DEAD");
        assertThat(problem.getProperties()).containsEntry("parameter", "status")
                .containsEntry("rejectedValue", "bogus");
    }

    @Test
    @DisplayName("非枚举参数只说期望的类型；类型未知时也不抛 NPE")
    void translatesNonEnumAndUnknownMismatch() throws Exception {
        assertThat(handler.handleTypeMismatch(mismatch("abc", Long.class, "id")).getDetail())
                .isEqualTo("参数 id 的取值不合法：abc，期望类型：Long");

        assertThat(handler.handleTypeMismatch(mismatch("abc", null, "id")).getDetail())
                .isEqualTo("参数 id 的取值不合法：abc，期望的类型未知");
    }

    private MethodArgumentTypeMismatchException mismatch(String value, Class<?> requiredType, String name)
            throws Exception {
        MethodParameter parameter = new MethodParameter(
                SettlementController.class.getDeclaredMethod("list", SettlementStatus.class), 0);
        return new MethodArgumentTypeMismatchException(value, requiredType, name, parameter,
                new IllegalArgumentException("conversion failed"));
    }

    @Test
    @DisplayName("兜底出口：父类没覆写的框架异常也给中文标题，不把英文原文当 detail")
    void fillsChineseTitleForUncoveredFrameworkExit() {
        MissingServletRequestParameterException ex = new MissingServletRequestParameterException("page", "int");

        ResponseEntity<Object> response = new ApiExceptionHandler().handleExceptionInternal(
                ex, null, new HttpHeaders(), HttpStatus.BAD_REQUEST, request());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getTitle()).isEqualTo("请求参数不合法");
        assertThat(problem.getDetail()).isEqualTo("请求未能完成：HTTP 400");
        // 父类塞进 body 的 detail 就是这句英文；一旦被沿用，前端又得按英文判断
        assertThat(problem.getDetail()).doesNotContain("Required parameter");
    }

    @Test
    @DisplayName("兜底出口：5xx 说「服务内部错误」，且不带出异常消息与类名")
    void hidesInternalDetailsOnServerError() {
        ResponseEntity<Object> response = new ApiExceptionHandler().handleExceptionInternal(
                new IllegalStateException("Connection refused: 127.0.0.1:3306"),
                null, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, request());

        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getTitle()).isEqualTo("服务内部错误");
        assertThat(problem.getDetail()).isEqualTo("请求未能完成：HTTP 500");
        assertThat(problem.getDetail()).doesNotContain("Connection refused").doesNotContain("IllegalState");
    }

    @Test
    @DisplayName("兜底出口：其余 4xx 归到「请求处理失败」，不与具体语义打架")
    void fallsBackForOtherClientErrors() {
        ResponseEntity<Object> response = new ApiExceptionHandler().handleExceptionInternal(
                new IllegalStateException("x"), null, new HttpHeaders(),
                HttpStatus.valueOf(422), request());

        assertThat(((ProblemDetail) response.getBody()).getTitle()).isEqualTo("请求处理失败");
    }

    @Test
    @DisplayName("兜底出口：409 单独给「请求与当前状态冲突」")
    void mapsConflictTitle() {
        ResponseEntity<Object> response = new ApiExceptionHandler().handleExceptionInternal(
                new IllegalStateException("x"), null, new HttpHeaders(), HttpStatus.CONFLICT, request());

        assertThat(((ProblemDetail) response.getBody()).getTitle()).isEqualTo("请求与当前状态冲突");
    }

    private static WebRequest request() {
        return new ServletWebRequest(new MockHttpServletRequest());
    }
}
