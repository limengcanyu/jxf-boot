package org.asura.arthas.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.lang.reflect.Method;
import java.util.List;

import org.asura.arthas.web.dto.QuoteRequest;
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
import org.springframework.web.context.request.WebRequest;

/**
 * 统一错误体（RFC 9457）。
 *
 * <p>三段处理的区别值得留意：{@code IllegalArgumentException} 是可预期的领域校验，回 400 并带上原因；
 * 字段级校验失败回 400 但把错误**平铺成顶层属性**（前端能直接标红输入框）；
 * 其它异常回 500 且**只回"服务内部错误"**——堆栈进日志，不进响应。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("领域校验失败 → 400，原因原样带回给调用方")
    void mapsIllegalArgumentToBadRequest() {
        ProblemDetail problem = handler.handleIllegalArgument(new IllegalArgumentException("数量必须大于 0，实际：0"));

        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getTitle()).isEqualTo("Bad Request");
        assertThat(problem.getDetail()).contains("数量必须大于 0");
    }

    @Test
    @DisplayName("未预期异常 → 500，且不把异常消息回给调用方")
    void hidesUnexpectedExceptionDetails() {
        ProblemDetail problem = handler.handleUnexpected(new IllegalStateException("数据库密码是 xxx"));

        assertThat(problem.getStatus()).isEqualTo(500);
        assertThat(problem.getTitle()).isEqualTo("Internal Server Error");
        assertThat(problem.getDetail()).isEqualTo("服务内部错误");
    }

    @Test
    @DisplayName("字段级校验失败：每个错误平铺成顶层属性，键就是字段名")
    void flattensFieldErrors() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new QuoteRequest(List.of()), "quoteRequest");
        binding.addError(new FieldError("quoteRequest", "lines", "lines 不能为空"));
        binding.addError(new FieldError("quoteRequest", "sku", "sku 不能为空"));
        MethodArgumentNotValidException exception = new MethodArgumentNotValidException(methodParameter(), binding);

        ResponseEntity<Object> response = handler.handleMethodArgumentNotValid(
                exception, new HttpHeaders(), HttpStatus.BAD_REQUEST, mock(WebRequest.class));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getTitle()).isEqualTo("Bad Request");
        assertThat(problem.getProperties())
                .containsEntry("lines", "lines 不能为空")
                .containsEntry("sku", "sku 不能为空");
    }

    @Test
    @DisplayName("状态码沿用传进来的那个，不自己写死 400")
    void keepsGivenStatus() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new QuoteRequest(List.of()), "quoteRequest");
        MethodArgumentNotValidException exception = new MethodArgumentNotValidException(methodParameter(), binding);

        ResponseEntity<Object> response = handler.handleMethodArgumentNotValid(
                exception, new HttpHeaders(), HttpStatus.CONFLICT, mock(WebRequest.class));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    private static MethodParameter methodParameter() throws NoSuchMethodException {
        Method method = OrderController.class.getMethod("quote", QuoteRequest.class);
        return new MethodParameter(method, 0);
    }
}