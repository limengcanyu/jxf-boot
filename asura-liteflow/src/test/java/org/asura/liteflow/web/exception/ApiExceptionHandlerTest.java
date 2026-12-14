package org.asura.liteflow.web.exception;

import org.asura.liteflow.exception.FlowExecutionException;
import org.asura.liteflow.exception.InsufficientStockException;
import org.asura.liteflow.exception.InvalidOrderException;
import org.asura.liteflow.exception.PaymentRejectedException;
import org.asura.liteflow.web.dto.PlaceOrderRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.context.request.ServletWebRequest;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 错误响应直接决定前端怎么提示，所以逐条验 problem 里的 title 与自定义字段。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("库存不足：409 + 带上 skuId / 需要数 / 可用数")
    void insufficientStock() {
        ProblemDetail problem = handler.handleInsufficientStock(new InsufficientStockException("SKU-3", 2, 0));

        assertThat(problem.getStatus()).isEqualTo(409);
        assertThat(problem.getTitle()).isEqualTo("库存不足");
        assertThat(problem.getProperties()).containsEntry("skuId", "SKU-3")
                .containsEntry("required", 2)
                .containsEntry("available", 0);
    }

    @Test
    @DisplayName("支付被拒：409 + 带上金额与限额")
    void paymentRejected() {
        ProblemDetail problem = handler.handlePaymentRejected(
                new PaymentRejectedException(new BigDecimal("6000"), new BigDecimal("5000")));

        assertThat(problem.getStatus()).isEqualTo(409);
        assertThat(problem.getTitle()).isEqualTo("支付被拒");
        assertThat(problem.getProperties()).containsEntry("singleLimit", new BigDecimal("5000"));
    }

    @Test
    @DisplayName("4xx 业务异常标题是「下单失败」，5xx 才是「流程执行失败」")
    void orderFlowTitleDependsOnStatus() {
        ProblemDetail badRequest = handler.handleOrderFlow(new InvalidOrderException("数量必须大于 0"));
        assertThat(badRequest.getTitle()).isEqualTo("下单失败");

        ProblemDetail serverError = handler.handleOrderFlow(new FlowExecutionException("chain", new RuntimeException("boom")));
        assertThat(serverError.getTitle()).isEqualTo("流程执行失败");
    }

    @Test
    @DisplayName("参数校验失败：字段名 -> 消息，同一字段只留第一条")
    void validationErrorsAreGroupedByField() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(
                new PlaceOrderRequest("", 0, null, null), "request");
        binding.rejectValue("skuId", "NotBlank", "skuId 不能为空");
        binding.rejectValue("quantity", "Min", "数量至少为 1");
        binding.rejectValue("quantity", "Max", "单笔最多 99 件");
        MethodArgumentNotValidException ex = new MethodArgumentNotValidException(
                new MethodParameter(PlaceOrderControllerProbe.class.getDeclaredMethod("probe", PlaceOrderRequest.class), 0),
                binding);

        var response = handler.handleMethodArgumentNotValid(ex, new HttpHeaders(), HttpStatus.BAD_REQUEST,
                new ServletWebRequest(new org.springframework.mock.web.MockHttpServletRequest()));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem.getTitle()).isEqualTo("参数校验失败");
        @SuppressWarnings("unchecked")
        var errors = (java.util.Map<String, String>) problem.getProperties().get("errors");
        assertThat(errors).containsEntry("skuId", "skuId 不能为空")
                .containsEntry("quantity", "数量至少为 1");
    }

    @Test
    @DisplayName("请求体不是合法 JSON：提示检查格式，而不是抛 500")
    void badJsonIs400() {
        var response = handler.handleHttpMessageNotReadable(
                new HttpMessageNotReadableException("bad", new MockHttpInputMessage("{oops".getBytes())),
                new HttpHeaders(), HttpStatus.BAD_REQUEST,
                new ServletWebRequest(new org.springframework.mock.web.MockHttpServletRequest()));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(((ProblemDetail) response.getBody()).getTitle()).isEqualTo("请求体格式错误");
    }

    /** 只为拿到一个带 {@link PlaceOrderRequest} 参数的 MethodParameter。 */
    static class PlaceOrderControllerProbe {
        void probe(PlaceOrderRequest request) {
            // 空实现
        }
    }
}
