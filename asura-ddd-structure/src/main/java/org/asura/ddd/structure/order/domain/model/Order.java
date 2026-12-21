package org.asura.ddd.structure.order.domain.model;

import org.asura.ddd.structure.order.domain.exception.IllegalOrderTransitionException;
import org.asura.ddd.structure.shared.exception.BadRequestException;

import java.math.BigDecimal;
import java.time.Instant;

import org.asura.ddd.structure.shared.time.DomainTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 订单聚合根。
 * <p>
 * 订单的全部业务规则都在这里：总金额由订单行算出来（不接受外部传入，否则可以被伪造）、
 * 状态只能沿 {@code PENDING → CONFIRMED → PAID → SHIPPED → COMPLETED} 前进，
 * 且只有未发货的订单能取消。
 * <p>
 * 与库存的协作由应用层负责：这个类不认识 {@code InventoryApi}，也不发事件——
 * 让它去调外部模块，聚合就没法单独测试了。
 */
public class Order {

    private final String id;
    private final String userId;
    private final List<OrderItem> items;
    private final ShippingAddress shippingAddress;
    private final Instant createdAt;
    private OrderStatus status;
    private Instant updatedAt;

    private Order(String id, String userId, List<OrderItem> items, ShippingAddress shippingAddress,
                  OrderStatus status, Instant createdAt, Instant updatedAt) {
        this.id = id;
        this.userId = userId;
        this.items = new ArrayList<>(items);
        this.shippingAddress = shippingAddress;
        this.status = status;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    /** 下单：订单行不能为空，初始状态 PENDING（库存已由应用层锁好）。 */
    public static Order place(String userId, ShippingAddress shippingAddress, List<OrderItem> items) {
        if (userId == null || userId.isBlank()) {
            throw new BadRequestException("下单人不能为空");
        }
        if (shippingAddress == null) {
            throw new BadRequestException("收货地址不能为空");
        }
        if (items == null || items.isEmpty()) {
            throw new BadRequestException("订单至少要有一个商品");
        }
        Instant now = DomainTime.now();
        return new Order(UUID.randomUUID().toString(), userId, items, shippingAddress, OrderStatus.PENDING, now, now);
    }

    public static Order reconstruct(String id, String userId, ShippingAddress shippingAddress, OrderStatus status,
                                    List<OrderItem> items, Instant createdAt, Instant updatedAt) {
        return new Order(id, userId, items, shippingAddress, status, createdAt, updatedAt);
    }

    public void confirm() {
        requireStatus(OrderStatus.PENDING, OrderStatus.CONFIRMED);
        transitionTo(OrderStatus.CONFIRMED);
    }

    public void pay() {
        requireStatus(OrderStatus.CONFIRMED, OrderStatus.PAID);
        transitionTo(OrderStatus.PAID);
    }

    public void ship() {
        requireStatus(OrderStatus.PAID, OrderStatus.SHIPPED);
        transitionTo(OrderStatus.SHIPPED);
    }

    public void complete() {
        requireStatus(OrderStatus.SHIPPED, OrderStatus.COMPLETED);
        transitionTo(OrderStatus.COMPLETED);
    }

    /**
     * 取消：只有还没发货的订单能取消。
     * <p>
     * 已发货意味着货物已经在路上，取消要走退货流程，不能一步改状态了事。
     */
    public void cancel() {
        if (status != OrderStatus.PENDING && status != OrderStatus.CONFIRMED) {
            throw new IllegalOrderTransitionException(status, OrderStatus.CANCELLED);
        }
        transitionTo(OrderStatus.CANCELLED);
    }

    /** 取消时需要退掉的库存数量，按商品聚合（同一商品可能出现在多行）。 */
    public List<StockRelease> stockReleases() {
        return items.stream()
                .collect(java.util.stream.Collectors.groupingBy(OrderItem::productId,
                        java.util.LinkedHashMap::new,
                        java.util.stream.Collectors.summingInt(OrderItem::quantity)))
                .entrySet().stream()
                .map(entry -> new StockRelease(entry.getKey(), entry.getValue()))
                .toList();
    }

    private void requireStatus(OrderStatus expected, OrderStatus target) {
        if (status != expected) {
            throw new IllegalOrderTransitionException(status, target);
        }
    }

    private void transitionTo(OrderStatus target) {
        this.status = target;
        this.updatedAt = DomainTime.now();
    }

    public BigDecimal totalAmount() {
        return items.stream().map(OrderItem::subtotal).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public String id() {
        return id;
    }

    public String userId() {
        return userId;
    }

    public List<OrderItem> items() {
        return List.copyOf(items);
    }

    public ShippingAddress shippingAddress() {
        return shippingAddress;
    }

    public OrderStatus status() {
        return status;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    /** 一次库存释放需要的商品与数量。 */
    public record StockRelease(String productId, int quantity) {
    }
}
