package org.asura.ddd.structure.order.infrastructure.persistence.converter;

import org.asura.ddd.structure.order.domain.model.Order;
import org.asura.ddd.structure.order.domain.model.OrderItem;
import org.asura.ddd.structure.order.domain.model.OrderStatus;
import org.asura.ddd.structure.order.domain.model.ShippingAddress;
import org.asura.ddd.structure.order.infrastructure.persistence.OrderEntity;
import org.asura.ddd.structure.order.infrastructure.persistence.OrderItemEntity;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 订单聚合与主从表的互转：主表字段、从表字段、状态字符串都不能漂。 */
class OrderConverterTest {

    @Test
    void toDomainMapsOrderAndItsLines() {
        OrderEntity entity = orderEntity();
        OrderItemEntity item = itemEntity();

        Order order = OrderConverter.toDomain(entity, List.of(item));

        assertThat(order.id()).isEqualTo("o1");
        assertThat(order.userId()).isEqualTo("u1");
        assertThat(order.status()).isEqualTo(OrderStatus.PENDING);
        assertThat(order.shippingAddress().detail()).isEqualTo("文三路 100 号");
        assertThat(order.items()).hasSize(1);
        assertThat(order.items().get(0).subtotal()).isEqualByComparingTo("798.00");
        assertThat(order.totalAmount()).isEqualByComparingTo("798.00");
    }

    @Test
    void toDomainToleratesOrderWithoutLines() {
        Order order = OrderConverter.toDomain(orderEntity(), List.of());

        assertThat(order.items()).isEmpty();
        assertThat(order.totalAmount()).isEqualByComparingTo("0");
    }

    @Test
    void toNewEntityStartsAtVersionOneAndCopiesState() {
        OrderEntity entity = OrderConverter.toNewEntity(order());

        assertThat(entity.getId()).isEqualTo("o1");
        assertThat(entity.getVersion()).isEqualTo(1L);
        assertThat(entity.getStatus()).isEqualTo("PENDING");
        assertThat(entity.getShippingZipCode()).isEqualTo("310000");
        assertThat(entity.getTotalAmount()).isEqualByComparingTo("798.00");
    }

    @Test
    void copyKeepsIdentityAndOverwritesMutableFields() {
        OrderEntity entity = orderEntity();
        entity.setVersion(9L);
        Order paid = Order.reconstruct("o1", "u2",
                new ShippingAddress("江苏省", "南京市", "鼓楼区", "中山路 8 号", "210000"),
                OrderStatus.PAID,
                List.of(OrderItem.reconstruct("l1", "p1", "机械键盘", new BigDecimal("399.00"), 3)),
                Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-03-01T00:00:00Z"));

        OrderConverter.copy(paid, entity);

        assertThat(entity.getId()).isEqualTo("o1");
        assertThat(entity.getVersion()).isEqualTo(9L);
        assertThat(entity.getUserId()).isEqualTo("u2");
        assertThat(entity.getStatus()).isEqualTo("PAID");
        assertThat(entity.getShippingCity()).isEqualTo("南京市");
        assertThat(entity.getTotalAmount()).isEqualByComparingTo("1197.00");
    }

    @Test
    void toItemEntityCarriesOrderId() {
        OrderItemEntity entity = OrderConverter.toItemEntity("o1", order().items().get(0));

        assertThat(entity.getOrderId()).isEqualTo("o1");
        assertThat(entity.getProductId()).isEqualTo("p1");
        assertThat(entity.getQuantity()).isEqualTo(2);
    }

    @Test
    void copyWritesEveryColumnOfAddressAndTimestamps() {
        OrderEntity entity = new OrderEntity();
        entity.setId("o1");
        Instant created = Instant.parse("2026-02-01T00:00:00Z");
        Instant updated = Instant.parse("2026-02-02T00:00:00Z");
        Order order = Order.reconstruct("o1", "u1",
                new ShippingAddress("浙江省", "杭州市", "西湖区", "文三路 100 号", "310000"),
                OrderStatus.PENDING,
                List.of(OrderItem.reconstruct("l1", "p1", "机械键盘", new BigDecimal("399.00"), 2)),
                created, updated);

        OrderConverter.copy(order, entity);

        // 收货地址是拆成五列存的：省市区任一列漏写，用户看到的地址就是错的，但金额与状态照样对
        assertThat(entity.getShippingProvince()).isEqualTo("浙江省");
        assertThat(entity.getShippingDistrict()).isEqualTo("西湖区");
        assertThat(entity.getShippingDetail()).isEqualTo("文三路 100 号");
        // 时间戳漏写会让「按更新时间排序」直接失效，也不影响主流程
        assertThat(entity.getCreatedAt()).isEqualTo(created);
        assertThat(entity.getUpdatedAt()).isEqualTo(updated);
    }

    @Test
    void toItemEntityWritesEveryColumnOfLine() {
        OrderItemEntity entity = OrderConverter.toItemEntity("o1", order().items().get(0));

        assertThat(entity.getId()).isEqualTo("l1");
        assertThat(entity.getProductName()).isEqualTo("机械键盘");
        assertThat(entity.getUnitPrice()).isEqualByComparingTo("399.00");
    }

    private static OrderEntity orderEntity() {
        OrderEntity entity = new OrderEntity();
        entity.setId("o1");
        entity.setUserId("u1");
        entity.setShippingProvince("浙江省");
        entity.setShippingCity("杭州市");
        entity.setShippingDistrict("西湖区");
        entity.setShippingDetail("文三路 100 号");
        entity.setShippingZipCode("310000");
        entity.setTotalAmount(new BigDecimal("798.00"));
        entity.setStatus("PENDING");
        entity.setVersion(1L);
        entity.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        entity.setUpdatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        return entity;
    }

    private static OrderItemEntity itemEntity() {
        OrderItemEntity entity = new OrderItemEntity();
        entity.setId("l1");
        entity.setOrderId("o1");
        entity.setProductId("p1");
        entity.setProductName("机械键盘");
        entity.setUnitPrice(new BigDecimal("399.00"));
        entity.setQuantity(2);
        return entity;
    }

    private static Order order() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        return Order.reconstruct("o1", "u1",
                new ShippingAddress("浙江省", "杭州市", "西湖区", "文三路 100 号", "310000"),
                OrderStatus.PENDING,
                List.of(OrderItem.reconstruct("l1", "p1", "机械键盘", new BigDecimal("399.00"), 2)), now, now);
    }
}