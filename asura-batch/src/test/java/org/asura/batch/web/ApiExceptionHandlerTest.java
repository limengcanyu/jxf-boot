package org.asura.batch.web;

import java.lang.reflect.Method;

import org.asura.batch.exception.JobNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 统一错误体。
 *
 * <p>这里是"客户端能看见什么"的最后一层：状态码、title、detail 三个字段任何一个改了，
 * 客户端的错误提示就会变样。字段校验失败还要把**每个字段的名字**带进 body——
 * 只回一句"参数错误"，调用方不知道自己错在哪。</p>
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("业务异常：状态码、title、detail 都来自异常本身")
    void apiExceptionKeepsStatusAndDetail() {
        ProblemDetail problem = handler.handleApiException(new JobNotFoundException("nope"));

        assertThat(problem.getStatus()).isEqualTo(404);
        assertThat(problem.getTitle()).isEqualTo("Not Found");
        assertThat(problem.getDetail()).isEqualTo("job 不存在：nope");
    }

    @Test
    @DisplayName("非法参数：400，不被兜底成 500")
    void illegalArgumentIsBadRequest() {
        ProblemDetail problem = handler.handleIllegalArgument(new IllegalArgumentException("runId 不合法"));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getTitle()).isEqualTo("Bad Request");
        assertThat(problem.getDetail()).isEqualTo("runId 不合法");
    }

    @Test
    @DisplayName("未知异常：500 且不回显内部消息（避免泄漏堆栈与路径）")
    void unexpectedIsInternalError() {
        ProblemDetail problem = handler.handleUnexpected(new IllegalStateException("SQL: select * from secret"));

        assertThat(problem.getStatus()).isEqualTo(500);
        assertThat(problem.getTitle()).isEqualTo("Internal Server Error");
        assertThat(problem.getDetail()).isEqualTo("服务内部错误");
        assertThat(problem.getDetail()).doesNotContain("secret");
    }

    @Test
    @DisplayName("字段校验失败：400，且每个出错字段的名字都进 body")
    void fieldErrorsAreExposedByName() throws Exception {
        Method method = SampleController.class.getDeclaredMethod("launch", String.class);
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "request");
        binding.addError(new FieldError("request", "runId", "runId 只能是字母、数字、下划线、短横线，长度 1~64"));
        MethodArgumentNotValidException exception =
                new MethodArgumentNotValidException(new MethodParameter(method, 0), binding);

        ResponseEntity<Object> response = handler.handleMethodArgumentNotValid(exception,
                new HttpHeaders(), HttpStatus.BAD_REQUEST, new ServletWebRequest(new MockHttpServletRequest()));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getDetail()).isEqualTo("请求参数校验失败");
        assertThat(problem.getProperties()).containsKey("runId");
    }

    /** 只为了拿到一个 MethodParameter，不参与运行。 */
    static class SampleController {
        @SuppressWarnings("unused")
        void launch(String body) {
        }
    }
}
