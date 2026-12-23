package org.asura.liteflow.service;

import org.asura.liteflow.domain.OrderContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class Slf4jAuditRecorderTest {

    @Test
    @DisplayName("默认审计实现只打日志：不抛异常，也不改上下文的金额与轨迹")
    void recordsWithoutTouchingContext() {
        OrderContext context = new OrderContext("SO-1", "SKU-1", 2, false, null);
        context.setOriginalAmount(new BigDecimal("200.00"));

        assertThatCode(() -> new Slf4jAuditRecorder().record(context)).doesNotThrowAnyException();

        assertThat(context.getExecutedNodes()).isEmpty();
        assertThat(context.getBypassFailures()).isEmpty();
        assertThat(context.getPayableAmount()).isEqualByComparingTo("200.00");
    }
}
