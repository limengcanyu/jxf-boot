package org.asura.flowable.web;

import org.asura.flowable.exception.TaskNotFoundException;
import org.asura.flowable.exception.WorkflowException;
import org.asura.flowable.web.exception.ApiExceptionHandler;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindingResult;
import org.springframework.validation.ObjectError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 异常处理器本身的行为：错误体的形状（RFC 7807 + code/errors 扩展字段）比状态码更容易写错。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("类级校验错误也要能摊平：不能强转 FieldError，键退回 objectName")
    void handlesObjectErrorUsingObjectName() {
        BindingResult bindingResult = mock(BindingResult.class);
        when(bindingResult.getAllErrors()).thenReturn(List.of(
                new ObjectError("leaveForm", "开始日期不能晚于结束日期")));
        MethodArgumentNotValidException ex = mock(MethodArgumentNotValidException.class);
        when(ex.getBindingResult()).thenReturn(bindingResult);

        ResponseEntity<ProblemDetail> response = handler.handleValidation(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        @SuppressWarnings("unchecked")
        Map<String, String> errors = (Map<String, String>) response.getBody().getProperties().get("errors");
        assertThat(errors).containsEntry("leaveForm", "开始日期不能晚于结束日期");
        assertThat(errors).doesNotContainKey("field");
    }

    @Test
    @DisplayName("业务异常保留自己的 code 与状态码，Content-Type 是 problem+json")
    void workflowExceptionKeepsCode() {
        ResponseEntity<ProblemDetail> response = handler.handleWorkflow(
                new TaskNotFoundException("t-404"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getHeaders().getContentType())
                .isEqualTo(org.springframework.http.MediaType.parseMediaType("application/problem+json"));
        assertThat(response.getBody().getProperties().get("code")).isEqualTo("TASK_NOT_FOUND");
    }

    @Test
    @DisplayName("自定义状态的业务异常不会被改写成 500")
    void customStatusIsPreserved() {
        ResponseEntity<ProblemDetail> response = handler.handleWorkflow(
                new WorkflowException("PROCESS_ALREADY_FINISHED", HttpStatus.CONFLICT, "已结束"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().getProperties().get("code")).isEqualTo("PROCESS_ALREADY_FINISHED");
    }

    @Test
    @DisplayName("路径写错是 404 API_NOT_FOUND，不是 500")
    void unknownPathIs404() {
        ResponseEntity<ProblemDetail> response = handler.handleNoResource(
                new NoResourceFoundException(HttpMethod.GET, "No static resource", "/api/nope"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody().getProperties().get("code")).isEqualTo("API_NOT_FOUND");
        assertThat(response.getBody().getDetail()).contains("/api/nope");
    }

    @Test
    @DisplayName("HTTP 方法不支持是 405，不是 500")
    void methodNotSupportedIs405() {
        ResponseEntity<ProblemDetail> response = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("DELETE"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getBody().getProperties().get("code")).isEqualTo("METHOD_NOT_ALLOWED");
        assertThat(response.getBody().getDetail()).contains("DELETE");
    }

    @Test
    @DisplayName("Content-Type 不支持是 415，不是 500")
    void mediaTypeNotSupportedIs415() {
        ResponseEntity<ProblemDetail> response = handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of()));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(response.getBody().getProperties().get("code")).isEqualTo("UNSUPPORTED_MEDIA_TYPE");
        assertThat(response.getBody().getDetail()).contains("text/plain");
    }

    @Test
    @DisplayName("title 一律用状态码的标准短语，不跟着 detail 走")
    void titleIsTheStatusReasonPhrase() {
        assertThat(handler.handleMediaTypeNotSupported(
                        new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of()))
                .getBody().getTitle()).isEqualTo("Unsupported Media Type");

        assertThat(handler.handleMethodNotSupported(
                        new HttpRequestMethodNotSupportedException("DELETE"))
                .getBody().getTitle()).isEqualTo("Method Not Allowed");

        assertThat(handler.handleNoResource(
                        new NoResourceFoundException(HttpMethod.GET, "No static resource", "/api/nope"))
                .getBody().getTitle()).isEqualTo("Not Found");

        assertThat(handler.handleWorkflow(
                        new WorkflowException("PROCESS_ALREADY_FINISHED", HttpStatus.CONFLICT, "已结束"))
                .getBody().getTitle()).isEqualTo("Conflict");
    }
}
