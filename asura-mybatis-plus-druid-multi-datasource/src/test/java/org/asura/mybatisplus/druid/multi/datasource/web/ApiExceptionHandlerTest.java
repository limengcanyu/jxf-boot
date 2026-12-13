package org.asura.mybatisplus.druid.multi.datasource.web;

import org.asura.mybatisplus.druid.multi.datasource.exception.BadRequestException;
import org.asura.mybatisplus.druid.multi.datasource.exception.ConflictException;
import org.asura.mybatisplus.druid.multi.datasource.exception.ResourceNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 异常翻译表：状态码是前端分流的唯一依据，选错就白重试。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("业务异常按自带状态码输出 400/404/409")
    void apiExceptionsKeepTheirStatus() {
        assertThat(handler.handleApiException(new BadRequestException("参数不对")).getStatus())
                .isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(handler.handleApiException(ResourceNotFoundException.of("订单", 1L)).getStatus())
                .isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(handler.handleApiException(new ConflictException("订单号已存在")).getStatus())
                .isEqualTo(HttpStatus.CONFLICT.value());
    }

    @Test
    @DisplayName("领域校验失败（IllegalArgumentException）→ 400")
    void illegalArgumentIsBadRequest() {
        ProblemDetail problem = handler.handleIllegalArgument(new IllegalArgumentException("amount 与订单行合计不一致"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).contains("amount");
    }

    @Test
    @DisplayName("字段校验失败 → 400，errors 里列字段与提示，重复字段只保留第一条")
    void validationErrorsAreGrouped() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Payload(), "request");
        binding.rejectValue("orderNo", "NotBlank", "orderNo 不能为空");
        binding.rejectValue("orderNo", "Size", "第二条不该出现");
        MethodArgumentNotValidException e = new MethodArgumentNotValidException(
                new MethodParameter(Endpoint.class.getDeclaredMethod("create", Payload.class), 0), binding);

        ProblemDetail problem = handler.handleInvalidBody(e);

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).isEqualTo("请求参数校验失败");
        assertThat(problem.getProperties()).containsKey("errors");
        @SuppressWarnings("unchecked")
        Map<String, String> errors = (Map<String, String>) problem.getProperties().get("errors");
        assertThat(errors).containsOnly(Map.entry("orderNo", "orderNo 不能为空"));
    }

    @Test
    @DisplayName("坏 JSON / 缺参数 / 类型不匹配 → 400，不再被兜底成 500")
    void clientErrorsAreBadRequest() {
        assertThat(handler.handleBadRequest(new HttpMessageNotReadableException(
                "JSON parse error", new MockHttpInputMessage(new byte[0]))).getStatus())
                .isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(handler.handleBadRequest(
                new MissingServletRequestParameterException("lang", "String")).getDetail())
                .isEqualTo("请求参数不合法");
        assertThat(handler.handleBadRequest(
                new MethodArgumentTypeMismatchException("abc", Long.class, "id", null, null)).getStatus())
                .isEqualTo(HttpStatus.BAD_REQUEST.value());
    }

    @Test
    @DisplayName("方法不支持 → 405")
    void methodNotSupportedIs405() {
        ProblemDetail problem = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("PUT"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED.value());
        assertThat(problem.getDetail()).isEqualTo("请求方法不支持");
    }

    @Test
    @DisplayName("未知异常 → 500，且不把内部信息泄漏给调用方")
    void unexpectedHidesInternals() {
        ProblemDetail problem = handler.handleUnexpected(new IllegalStateException("db password=123456"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(problem.getDetail()).isEqualTo("服务内部错误");
    }

    /** 只用于拿到带注解的 MethodParameter。 */
    static class Endpoint {

        @SuppressWarnings("unused")
        public void create(Payload payload) {
        }
    }

    /** 可写 Bean，供 BeanPropertyBindingResult 解析字段。 */
    static class Payload {

        private String orderNo;

        public String getOrderNo() {
            return orderNo;
        }

        public void setOrderNo(String orderNo) {
            this.orderNo = orderNo;
        }
    }

}