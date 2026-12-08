package org.asura.statemachine.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OrderStatusTest {

    @Test
    @DisplayName("解析大小写不敏感，允许首尾空格")
    void parseIsCaseInsensitive() {
        assertThat(OrderStatus.parse("paid")).contains(OrderStatus.PAID);
        assertThat(OrderStatus.parse("  Shipped ")).contains(OrderStatus.SHIPPED);
    }

    @Test
    @DisplayName("未知或空值返回空，不用异常做控制流")
    void parseReturnEmptyForUnknown() {
        assertThat(OrderStatus.parse("TELEPORT")).isEmpty();
        assertThat(OrderStatus.parse("")).isEmpty();
        assertThat(OrderStatus.parse(null)).isEmpty();
    }

    @Test
    @DisplayName("每个状态都有中文描述")
    void everyStatusHasDescription() {
        assertThat(OrderStatus.values()).allSatisfy(status ->
                assertThat(status.getDescription()).isNotBlank());
    }
}