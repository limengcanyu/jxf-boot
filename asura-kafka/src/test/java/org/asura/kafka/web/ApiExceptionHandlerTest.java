package org.asura.kafka.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.asura.kafka.domain.OrderEvent;
import org.asura.kafka.exception.OrderEventPublishException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MethodArgumentNotValidException;

/**
 * 异常到 HTTP 的映射。
 *
 * <p>三条语义必须分开：投递失败是 503（可重试）、参数不合法是 400（改请求）、
 * 其余才是 500。全塞 500 会让调用方对"改一下参数就能成功"的请求做无谓重试。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    @DisplayName("投递失败 → 503，标题“消息投递失败”，detail 带原始消息")
    void publishFailureIsServiceUnavailable() {
        ProblemDetail problem = handler.handlePublishFailure(
                new OrderEventPublishException("等待 Kafka 确认超时"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
        assertThat(problem.getTitle()).isEqualTo("消息投递失败");
        assertThat(problem.getDetail()).isEqualTo("等待 Kafka 确认超时");
    }

    @Test
    @DisplayName("校验失败 → 400，detail 是“字段 默认消息”")
    void validationFailureListsFirstFieldError() {
        MethodArgumentNotValidException e = ValidationErrorSupport.oneFieldError("quantity", "must be greater than or equal to 1");

        ProblemDetail problem = handler.handleValidation(e);

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getTitle()).isEqualTo("参数校验失败");
        assertThat(problem.getDetail()).isEqualTo("quantity must be greater than or equal to 1");
    }

    @Test
    @DisplayName("兜底 → 500，detail 不泄露内部异常文本")
    void unexpectedIsInternalErrorWithoutLeak() {
        ProblemDetail problem = handler.handleUnexpected(new IllegalStateException("数据库密码在堆栈里"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(problem.getTitle()).isEqualTo("服务内部错误");
        assertThat(problem.getDetail()).isEqualTo("服务内部错误").doesNotContain("数据库密码");
    }

    @Test
    @DisplayName("事件对象按 record 语义比较（供 tracker 断言用）")
    void orderEventEquality() {
        OrderEvent a = new OrderEvent("o-1", "键盘", 1, new BigDecimal("1.00"));
        OrderEvent b = new OrderEvent("o-1", "键盘", 1, new BigDecimal("1.00"));

        assertThat(a).isEqualTo(b);
    }
}