package org.asura.statemachine.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 事件解析：外部协议传进来的是字符串，大小写与空白都不该由调用方操心。
 *
 * <p>和 {@link OrderStatus} 一样返回 {@code Optional} 而不是抛异常——
 * "未知事件"是正常输入的一种，由控制器翻译成 400，不用异常做控制流。</p>
 */
class OrderEventTest {

    @Test
    @DisplayName("枚举名即协议代码，大小写不敏感，允许首尾空格")
    void parseNormalizes() {
        assertThat(OrderEvent.parse("PAY")).contains(OrderEvent.PAY);
        assertThat(OrderEvent.parse("pay")).contains(OrderEvent.PAY);
        assertThat(OrderEvent.parse("  Refund ")).contains(OrderEvent.REFUND);
    }

    @Test
    @DisplayName("空值、空白串、未知事件都返回空")
    void parseReturnsEmpty() {
        assertThat(OrderEvent.parse(null)).isEmpty();
        assertThat(OrderEvent.parse("   ")).isEmpty();
        assertThat(OrderEvent.parse("TELEPORT")).isEmpty();
    }

    @Test
    @DisplayName("六个事件都有中文描述，且没有留下未使用的常量（如早期草案里的 REVERT）")
    void descriptions() {
        assertThat(OrderEvent.values()).hasSize(6).allSatisfy(event ->
                assertThat(event.getDescription()).isNotBlank());
        assertThat(OrderEvent.PAY.getDescription()).isEqualTo("支付");
        assertThat(OrderEvent.COMPLETE.getDescription()).isEqualTo("确认收货");
    }
}