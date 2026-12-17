package org.asura.liteflow.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationGatewayTest {

    @Test
    @DisplayName("正常配置：发送不抛异常")
    void sendSucceedsWhenHealthy() {
        NotificationGateway gateway = new NotificationGateway(false);

        assertThatCode(() -> gateway.send("SO-1", new BigDecimal("100.00")))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("demo.notify.fail=true：模拟网关不可达，抛出去由调用方决定降级")
    void sendFailsWhenSwitchOn() {
        NotificationGateway gateway = new NotificationGateway(true);

        assertThatThrownBy(() -> gateway.send("SO-1", new BigDecimal("100.00")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("demo.notify.fail");
    }
}