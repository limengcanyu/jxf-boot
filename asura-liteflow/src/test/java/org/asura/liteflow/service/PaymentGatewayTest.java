package org.asura.liteflow.service;

import org.asura.liteflow.config.PaymentProperties;
import org.asura.liteflow.exception.PaymentRejectedException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentGatewayTest {

    private final PaymentGateway gateway = new PaymentGateway(new PaymentProperties(new BigDecimal("5000")));

    @Test
    @DisplayName("限额内放行；刚好等于限额也放行（用 > 而不是 >=，差一分钱不该变红）")
    void withinLimitPasses() {
        assertThatCode(() -> gateway.pay("SO-1", new BigDecimal("4999.99"))).doesNotThrowAnyException();
        assertThatCode(() -> gateway.pay("SO-1", new BigDecimal("5000.00"))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("超限拒付，异常里带金额和限额，方便前端提示")
    void overLimitRejected() {
        assertThatThrownBy(() -> gateway.pay("SO-1", new BigDecimal("5000.01")))
                .isInstanceOfSatisfying(PaymentRejectedException.class, ex -> {
                    assertThat(ex.getAmount()).isEqualByComparingTo("5000.01");
                    assertThat(ex.getLimit()).isEqualByComparingTo("5000");
                    assertThat(ex.getStatus().value()).isEqualTo(409);
                });
    }

    @Test
    @DisplayName("没配限额时按 5000 兜底，不会因为 null 直接 NPE")
    void nullLimitFallsBack() {
        PaymentGateway lenient = new PaymentGateway(new PaymentProperties(null));

        assertThatCode(() -> lenient.pay("SO-1", new BigDecimal("5000"))).doesNotThrowAnyException();
    }
}
