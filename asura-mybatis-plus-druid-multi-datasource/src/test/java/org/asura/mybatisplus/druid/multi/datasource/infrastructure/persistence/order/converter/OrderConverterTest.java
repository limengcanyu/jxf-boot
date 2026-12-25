package org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.order.converter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.asura.mybatisplus.druid.multi.datasource.domain.Order;
import org.asura.mybatisplus.druid.multi.datasource.domain.OrderItem;
import org.asura.mybatisplus.druid.multi.datasource.domain.OrderStatus;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.order.entity.OrderEntity;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.order.entity.OrderItemEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OrderConverterTest {

    private final OrderConverter converter = new OrderConverter();

    @Test
    @DisplayName("toEntity 把 null 版本号写成 0（DB 默认值对 MP 不生效）")
    void toEntityDefaultsVersionToZero() {
        Order order = Order.create("SO-1", 1L, 2L,
                List.of(new OrderItem("机械键盘", 1, new BigDecimal("199.00"))));

        OrderEntity entity = converter.toEntity(order);

        assertThat(entity.getId()).isNull();
        assertThat(entity.getOrderNo()).isEqualTo("SO-1");
        assertThat(entity.getUserId()).isEqualTo(1L);
        assertThat(entity.getCompanyId()).isEqualTo(2L);
        assertThat(entity.getAmount()).isEqualByComparingTo("199.00");
        assertThat(entity.getStatus()).isEqualTo("CREATED");
        assertThat(entity.getVersion()).isZero();
        assertThat(entity.getCreatedAt()).isNotNull();
    }

    @Test
    @DisplayName("toEntity 保留已有版本号")
    void toEntityKeepsVersion() {
        Order order = new Order(1L, "SO-1", 1L, 2L, new BigDecimal("199.00"),
                OrderStatus.CANCELLED, List.of(new OrderItem("键盘", 1, new BigDecimal("199.00"))),
                Instant.EPOCH, 3);

        assertThat(converter.toEntity(order).getVersion()).isEqualTo(3);
        // 已有主键必须带过去，否则"取消订单"这类更新会被当成插入
        assertThat(converter.toEntity(order).getId()).isEqualTo(1L);
    }

    @Test
    @DisplayName("toDomain 还原状态与明细")
    void toDomainRestoresStatusAndItems() {
        OrderEntity entity = new OrderEntity();
        entity.setId(5L);
        entity.setOrderNo("SO-5");
        entity.setUserId(1L);
        entity.setCompanyId(2L);
        entity.setAmount(new BigDecimal("60.00"));
        entity.setStatus("CANCELLED");
        entity.setCreatedAt(Instant.EPOCH);
        entity.setVersion(2);

        Order order = converter.toDomain(entity,
                List.of(new OrderItem("鼠标垫", 2, new BigDecimal("30.00"))));

        assertThat(order.id()).isEqualTo(5L);
        assertThat(order.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.version()).isEqualTo(2);
        assertThat(order.items()).hasSize(1);
    }

    @Test
    @DisplayName("订单行双向转换，实体 id 也能读写")
    void itemMapping() {
        OrderItem item = new OrderItem("机械键盘", 2, new BigDecimal("199.005"));

        OrderItemEntity entity = converter.toItemEntity(7L, item);

        assertThat(entity.getOrderId()).isEqualTo(7L);
        assertThat(entity.getProductName()).isEqualTo("机械键盘");
        assertThat(entity.getQuantity()).isEqualTo(2);
        assertThat(entity.getPrice()).isEqualByComparingTo("199.01");

        entity.setId(99L);
        assertThat(entity.getId()).isEqualTo(99L);
        assertThat(converter.toItemDomain(entity).subtotal()).isEqualByComparingTo("398.02");
    }

}