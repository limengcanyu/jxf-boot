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
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 错误响应直接决定前端怎么提示，所以逐条验 problem 里的 title 与自定义字段。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("库存不足：409 + 带上 skuId / 需要数 / 可用数")
    void insufficientStock() {
        // 可用数刻意取非 0：写 0 的话，把 available 属性删掉或恒返 0 都看不出来
        ProblemDetail problem = handler.handleInsufficientStock(new InsufficientStockException("SKU-3", 5, 3));

        assertThat(problem.getStatus()).isEqualTo(409);
        assertThat(problem.getTitle()).isEqualTo("库存不足");
        assertThat(problem.getProperties()).containsEntry("skuId", "SKU-3")
                .containsEntry("required", 5)
                .containsEntry("available", 3);
    }

    @Test
    @DisplayName("支付被拒：409 + 带上金额与限额")
    void paymentRejected() {
        ProblemDetail problem = handler.handlePaymentRejected(
                new PaymentRejectedException(new BigDecimal("6000"), new BigDecimal("5000")));

        assertThat(problem.getStatus()).isEqualTo(409);
        assertThat(problem.getTitle()).isEqualTo("支付被拒");
        // 两个属性都要断言：只钉限额时，把 amount 删掉前端就只剩"限额 5000"、不知道被拒的是多少钱
        assertThat(problem.getProperties())
                .containsEntry("amount", new BigDecimal("6000"))
                .containsEntry("singleLimit", new BigDecimal("5000"));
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
                new ServletWebRequest(new MockHttpServletRequest()));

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
                new ServletWebRequest(new MockHttpServletRequest()));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem.getTitle()).isEqualTo("请求体格式错误");
        assertThat(problem.getDetail()).isEqualTo("请求体无法解析，请检查 JSON 格式与字段类型");
        assertThat(problem.getProperties()).isNullOrEmpty();
    }

    @Test
    @DisplayName("字段类型不匹配：detail 与 field 都指出是 quantity，不让人猜")
    void typeMismatchPointsToField() {
        var mapper = JsonMapper.builder().build();
        Throwable cause = catchJackson(() -> mapper.readValue(
                "{\"skuId\":\"SKU-1\",\"quantity\":\"abc\"}", PlaceOrderRequest.class));

        ProblemDetail problem = bodyOf(handler.handleHttpMessageNotReadable(
                new HttpMessageNotReadableException("bad", cause, new MockHttpInputMessage(new byte[0])),
                new HttpHeaders(), HttpStatus.BAD_REQUEST, new ServletWebRequest(new MockHttpServletRequest())));

        assertThat(problem.getTitle()).isEqualTo("请求体格式错误");
        assertThat(problem.getDetail()).contains("quantity");
        assertThat(problem.getProperties()).containsEntry("field", "quantity");
    }

    @Test
    @DisplayName("未知字段：直接点名 isVip，避免 VIP 用户被静默按原价成单")
    void unknownFieldIsNamed() {
        var mapper = JsonMapper.builder()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
        Throwable cause = catchJackson(() -> mapper.readValue(
                "{\"skuId\":\"SKU-1\",\"quantity\":1,\"isVip\":true}", PlaceOrderRequest.class));

        ProblemDetail problem = bodyOf(handler.handleHttpMessageNotReadable(
                new HttpMessageNotReadableException("bad", cause, new MockHttpInputMessage(new byte[0])),
                new HttpHeaders(), HttpStatus.BAD_REQUEST, new ServletWebRequest(new MockHttpServletRequest())));

        assertThat(problem.getDetail()).contains("未知字段").contains("isVip");
    }

    @Test
    @DisplayName("404：标题中文、detail 给出请求的路径")
    void notFoundIsChinese() {
        var response = internal(new NoResourceFoundException(HttpMethod.GET, "/api/nope", "api/nope"),
                HttpStatus.NOT_FOUND);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(bodyOf(response).getTitle()).isEqualTo("接口不存在");
        assertThat(bodyOf(response).getDetail()).isEqualTo("接口不存在：/api/nope");
    }

    @Test
    @DisplayName("405：标题中文、detail 说清不支持哪个方法、可用哪些方法，并保留 Allow 头")
    void methodNotSupportedIsChinese() {
        HttpHeaders headers = new HttpHeaders();
        headers.setAllow(Set.of(HttpMethod.POST));
        var response = handler.handleExceptionInternal(
                new HttpRequestMethodNotSupportedException("GET", List.of("POST")), null, headers,
                HttpStatus.METHOD_NOT_ALLOWED, new ServletWebRequest(new MockHttpServletRequest()));

        assertThat(bodyOf(response).getTitle()).isEqualTo("请求方法不支持");
        assertThat(bodyOf(response).getDetail()).contains("GET").contains("POST");
        assertThat(response.getHeaders().getAllow()).contains(HttpMethod.POST);

        // 框架没带可用方法集合时不能拼出 "null"，要明确写「无」
        var bare = internal(new HttpRequestMethodNotSupportedException("GET"), HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(bodyOf(bare).getDetail()).isEqualTo("该接口不支持 GET 方法，可用方法：无");
    }

    @Test
    @DisplayName("嵌套数组里的字段：路径拼成 items[0].qty，前端能直接定位")
    void fieldPathHandlesNestedArray() {
        var mapper = JsonMapper.builder().build();
        Throwable cause = catchJackson(() -> mapper.readValue(
                "{\"items\":[{\"qty\":\"x\"}]}", Basket.class));
        assertThat(ApiExceptionHandler.fieldPathOf(cause)).isEqualTo("items[0].qty");
        assertThat(ApiExceptionHandler.readableDetail(cause, ApiExceptionHandler.fieldPathOf(cause)))
                .isEqualTo("请求体无法解析：字段 items[0].qty 的类型不匹配或格式有误");
    }

    @Test
    @DisplayName("既无属性名也无下标的根引用：路径留空，不拼出 \"null\"")
    void fieldPathIgnoresRootReference() {
        JacksonException.Reference reference = mock(JacksonException.Reference.class);
        when(reference.getPropertyName()).thenReturn(null);
        when(reference.getIndex()).thenReturn(-1);
        DatabindException cause = mock(DatabindException.class);
        when(cause.getPath()).thenReturn(List.of(reference));

        assertThat(ApiExceptionHandler.fieldPathOf(cause)).isEmpty();
    }

    record Basket(List<Item> items) {
    }

    record Item(int qty) {
    }

    @Test
    @DisplayName("415：标题中文、detail 说清不支持的 Content-Type 与可用的")
    void unsupportedMediaTypeIsChinese() {
        var response = internal(new HttpMediaTypeNotSupportedException(
                MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)), HttpStatus.UNSUPPORTED_MEDIA_TYPE);

        assertThat(bodyOf(response).getTitle()).isEqualTo("不支持的请求类型");
        assertThat(bodyOf(response).getDetail()).contains("text/plain").contains("application/json");
    }

    @Test
    @DisplayName("406：标题中文，且强制 problem+json，否则响应体会是空")
    void notAcceptableIsChinese() {
        var response = internal(new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_JSON)),
                HttpStatus.NOT_ACCEPTABLE);

        assertThat(bodyOf(response).getTitle()).isEqualTo("不支持的响应类型");
        assertThat(bodyOf(response).getDetail()).contains("application/json");
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    @DisplayName("其它 4xx 与 5xx 兜底文案：请求不合法 / 服务内部错误")
    void genericInternalUsesChineseFallback() {
        ProblemDetail clientError = bodyOf(internal(new IllegalStateException("x"), HttpStatus.BAD_REQUEST));
        assertThat(clientError.getTitle()).isEqualTo("请求不合法");
        assertThat(clientError.getDetail()).isEqualTo("请求无法处理，请检查请求参数");

        ProblemDetail serverError =
                bodyOf(internal(new IllegalStateException("x"), HttpStatus.INTERNAL_SERVER_ERROR));
        assertThat(serverError.getTitle()).isEqualTo("服务内部错误");
        // 5xx 的 detail 不能露出内部异常信息，也不能和 4xx 共用一句
        assertThat(serverError.getDetail()).isEqualTo("服务处理请求时发生内部错误");
    }

    private ResponseEntity<Object> internal(Exception ex, HttpStatusCode status) {
        return handler.handleExceptionInternal(ex, null, new HttpHeaders(), status,
                new ServletWebRequest(new MockHttpServletRequest()));
    }

    private static ProblemDetail bodyOf(ResponseEntity<Object> response) {
        return (ProblemDetail) response.getBody();
    }

    private static Throwable catchJackson(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException ex) {
            return ex;
        }
        throw new AssertionError("期望 Jackson 抛异常");
    }

    /** 只为拿到一个带 {@link PlaceOrderRequest} 参数的 MethodParameter。 */
    static class PlaceOrderControllerProbe {
        void probe(PlaceOrderRequest request) {
            // 空实现
        }
    }
}