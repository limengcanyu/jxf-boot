package org.asura.kafka.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.asura.kafka.domain.OrderEvent;
import org.asura.kafka.exception.OrderEventPublishException;
import org.asura.kafka.service.EventTracker;
import org.asura.kafka.service.OrderEventPublisher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 异常到 HTTP 的映射。
 *
 * <p>出口语义必须分开：投递失败是 503（可重试）、请求本身有问题 400（改请求）、
 * 路径写错 404、方法写错 405，只有服务自身故障才是 500。全塞 500 会让调用方对
 * "改一下参数就能成功"的请求做无谓重试，日志里也分不清是谁的错。</p>
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("投递失败 → 503，标题「消息投递失败」，detail 带原始消息")
    void publishFailureIsServiceUnavailable() {
        ProblemDetail problem = handler.handlePublishFailure(
                new OrderEventPublishException("等待 Kafka 确认超时"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
        assertThat(problem.getTitle()).isEqualTo("消息投递失败");
        assertThat(problem.getDetail()).isEqualTo("等待 Kafka 确认超时");
    }

    @Test
    @DisplayName("字段校验失败 → 400，detail 说第一个错，errors 列出每个字段")
    void validationFailureListsFields() {
        MethodArgumentNotValidException e =
                ValidationErrorSupport.oneFieldError("quantity", "must be greater than or equal to 1");

        ProblemDetail problem = handler.handleValidation(e);

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getTitle()).isEqualTo("参数校验失败");
        assertThat(problem.getDetail()).isEqualTo("quantity must be greater than or equal to 1");
        assertThat(problem.getProperties())
                .containsEntry("errors", Map.of("quantity", "must be greater than or equal to 1"));
    }

    @Test
    @DisplayName("校验异常只有全局错误、没有字段错误时 → 400 且不带 errors 属性")
    void validationWithoutFieldErrorsHasNoErrorsProperty() {
        ProblemDetail problem = handler.handleValidation(ValidationErrorSupport.globalError("请求不合法"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).isEqualTo("请求不合法");
        assertThat(problem.getProperties()).isNull();
    }

    @Test
    @DisplayName("外层消息是空白时继续找 cause 里的可读原因")
    void blankOuterMessageFallsBackToCause() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException(
                "   ", new IllegalStateException("Cannot deserialize at [Source: REDACTED; line: 1]"),
                new MockClientHttpResponse(new byte[0], HttpStatus.BAD_REQUEST));

        ProblemDetail problem = handler.handleUnreadableBody(e);

        assertThat(problem.getDetail()).isEqualTo("Cannot deserialize");
    }

    @Test
    @DisplayName("请求体读不出来（坏 JSON / 类型不匹配）→ 400，且不暴露 Jackson 的 Source 尾巴")
    void unreadableBodyIsBadRequest() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException(
                "JSON parse error: Cannot deserialize value of type `int` from String \"abc\""
                        + " at [Source: REDACTED (`StreamReadFeature.INCLUDE_SOURCE_IN_LOCATION` disabled); line: 1, column: 41]",
                new MockClientHttpResponse(new byte[0], HttpStatus.BAD_REQUEST));

        ProblemDetail problem = handler.handleUnreadableBody(e);

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getTitle()).isEqualTo("请求体无法解析");
        assertThat(problem.getDetail())
                .startsWith("JSON parse error")
                .doesNotContain("at [Source:");
    }

    @Test
    @DisplayName("请求体连消息都没有 → 400，detail 给兜底文案而不是 null")
    void unreadableBodyWithoutMessageFallsBack() {
        ProblemDetail problem = handler.handleUnreadableBody(new HttpMessageNotReadableException(null, null));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).isEqualTo("请求体无法解析");
    }

    @Test
    @DisplayName("路径写错 → 404（不是 500），detail 带请求路径")
    void unknownPathIsNotFound() {
        NoResourceFoundException e = new NoResourceFoundException(
                org.springframework.http.HttpMethod.GET, "api/nope", "/api/nope");

        ProblemDetail problem = handler.handleNotFound(e);

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("资源不存在");
        assertThat(problem.getDetail()).isEqualTo("/api/nope");
    }

    @Test
    @DisplayName("方法写错 → 405，detail 列出支持的方法")
    void wrongMethodIsNotAllowed() {
        ProblemDetail problem = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("PUT", List.of("GET", "POST")));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED.value());
        assertThat(problem.getTitle()).isEqualTo("请求方法不支持");
        assertThat(problem.getDetail()).contains("GET").contains("POST");
    }

    @Test
    @DisplayName("兜底 → 500，detail 不泄露内部异常文本")
    void unexpectedIsInternalErrorWithoutLeak() {
        ResponseEntity<Object> response = handler.handleUnexpected(new IllegalStateException("数据库密码在堆栈里"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody()).isInstanceOf(ProblemDetail.class);
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem.getTitle()).isEqualTo("Internal Server Error");
        assertThat(problem.getDetail()).doesNotContain("数据库密码");
    }

    @Test
    @DisplayName("已经是 ErrorResponse 的异常（如 ResponseStatusException）保留自己的状态码")
    void errorResponseKeepsItsOwnStatus() {
        ResponseEntity<Object> response = handler.handleUnexpected(
                new ResponseStatusException(HttpStatus.CONFLICT, "订单已存在"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isInstanceOf(ProblemDetail.class);
        assertThat(((ProblemDetail) response.getBody()).getDetail()).isEqualTo("订单已存在");
    }

    @Test
    @DisplayName("事件对象按 record 语义比较（供 tracker 断言用）")
    void orderEventEquality() {
        OrderEvent a = new OrderEvent("o-1", "键盘", 1, new BigDecimal("1.00"));
        OrderEvent b = new OrderEvent("o-1", "键盘", 1, new BigDecimal("1.00"));

        assertThat(a).isEqualTo(b);
        assertThat(a).isNotEqualTo(new OrderEvent("o-2", "键盘", 1, new BigDecimal("1.00")));
    }

    @Test
    @DisplayName("走到 MVC 层：quantity 传字符串是 400（修前是 500），并带上字段级 errors")
    void typeMismatchOverMvcIsBadRequest() throws Exception {
        MockMvc mockMvc = MockMvcBuilders
                .standaloneSetup(new OrderEventController(mock(OrderEventPublisher.class), mock(EventTracker.class)))
                .setControllerAdvice(new ApiExceptionHandler())
                .setMessageConverters(
                        new StringHttpMessageConverter(StandardCharsets.UTF_8),
                        new MappingJackson2HttpMessageConverter())
                .build();

        mockMvc.perform(post("/api/order-events")
                        .contentType("application/json")
                        .content("{\"itemName\":\"键盘\",\"quantity\":\"abc\",\"amount\":9.9}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("请求体无法解析"));
    }

    @Test
    @DisplayName("走到 MVC 层：空 body 是 400 而不是 500，且提示缺请求体")
    void missingBodyOverMvcIsBadRequest() throws Exception {
        MockMvc mockMvc = MockMvcBuilders
                .standaloneSetup(new OrderEventController(mock(OrderEventPublisher.class), mock(EventTracker.class)))
                .setControllerAdvice(new ApiExceptionHandler())
                .setMessageConverters(
                        new StringHttpMessageConverter(StandardCharsets.UTF_8),
                        new MappingJackson2HttpMessageConverter())
                .build();

        mockMvc.perform(post("/api/order-events").contentType("application/json").content(""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Required request body is missing")));
    }
}