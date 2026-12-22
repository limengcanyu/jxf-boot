package org.asura.mybatisplus.sharding.jdbc.domain;

import java.math.BigDecimal;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderTest {

    @Test
    void createLeavesIdNullForShardingKeyGenerator() {
        Order order = Order.create("SO-1", 1L, new BigDecimal("9.90"));

        // id 必须为空：否则 MP 会把自造的主键拼进 INSERT，分片层的雪花算法就被绕过了
        assertThat(order.id()).isNull();
        assertThat(order.status()).isEqualTo(OrderStatus.CREATED);
        assertThat(order.createdAt()).isNotNull();
    }

    @Test
    void rejectsNullOrderNo() {
        assertThatThrownBy(() -> Order.create(null, 1L, BigDecimal.TEN))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("orderNo");
    }

    @Test
    void rejectsBlankOrderNo() {
        assertThatThrownBy(() -> Order.create(" ", 1L, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("orderNo");
    }

    @Test
    void rejectsMissingUserIdBecauseItIsTheShardingKey() {
        assertThatThrownBy(() -> Order.create("SO-1", null, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("userId");
    }

    @Test
    void rejectsNullAmount() {
        assertThatThrownBy(() -> Order.create("SO-1", 1L, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("amount");
    }

    @Test
    void rejectsNonPositiveAmount() {
        assertThatThrownBy(() -> Order.create("SO-1", 1L, new BigDecimal("-1")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("amount");
        assertThatThrownBy(() -> Order.create("SO-1", 1L, BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("amount");
    }

    @Test
    void fillsDefaultsWhenStatusAndTimestampAreMissing() {
        Order order = new Order(1L, "SO-1", 2L, BigDecimal.TEN, null, null);

        assertThat(order.status()).isEqualTo(OrderStatus.CREATED);
        assertThat(order.createdAt()).isBeforeOrEqualTo(Instant.now());
    }

    @Test
    void cancelIsIdempotentAndKeepsOtherFields() {
        Order created = new Order(7L, "SO-1", 2L, BigDecimal.TEN, OrderStatus.CREATED, Instant.EPOCH);

        Order cancelled = created.cancel();

        assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(cancelled.isCancelled()).isTrue();
        assertThat(cancelled.id()).isEqualTo(7L);
        assertThat(cancelled.cancel()).isSameAs(cancelled);
    }

    /**
     * 金额上限与列定义 {@code DECIMAL(12,2)} 对齐，领域对象自己也要挡：
     * 仓储/转换器直接构造订单时同样不能把超范围的值送进 MySQL。
     */
    @Test
    void rejectsAmountBeyondTheDecimalColumn() {
        assertThatThrownBy(() -> new Order(null, "SO-1", 1L, new BigDecimal("10000000000.00"),
                OrderStatus.CREATED, Instant.now()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("10 位整数");
    }
}
