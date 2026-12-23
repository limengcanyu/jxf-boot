package org.asura.mybatisplus.druid.multi.datasource.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 订单聚合，住在订单库。订单头 {@code t_order} 与订单行 {@code t_order_item} 同库，
 * 所以它们的写入可以放进同一个本地事务。
 *
 * @param version 乐观锁版本号，取消订单时用 {@code @Version} 语义防止并发覆盖
 */
public record Order(Long id,
                    String orderNo,
                    Long userId,
                    Long companyId,
                    BigDecimal amount,
                    OrderStatus status,
                    List<OrderItem> items,
                    Instant createdAt,
                    Integer version) {

    /** {@code t_order.order_no} 是 {@code VARCHAR(64)}。 */
    public static final int MAX_ORDER_NO_LENGTH = 64;

    /** {@code t_order.amount} 是 {@code DECIMAL(12,2)} 的上限：10 位整数 + 2 位小数。 */
    public static final BigDecimal MAX_AMOUNT = new BigDecimal("9999999999.99");

    public Order {
        if (orderNo == null || orderNo.isBlank()) {
            throw new IllegalArgumentException("orderNo 不能为空");
        }
        if (orderNo.length() > MAX_ORDER_NO_LENGTH) {
            throw new IllegalArgumentException("orderNo 不能超过 " + MAX_ORDER_NO_LENGTH
                    + " 个字符，收到 " + orderNo.length());
        }
        if (userId == null || companyId == null) {
            throw new IllegalArgumentException("userId 与 companyId 不能为空");
        }
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("订单至少需要一个订单行");
        }
        items = List.copyOf(items);
        // 同一订单里不能有两个同名商品：t_order_item 上有 uk_t_order_item_order_product，
        // 撞进去抛的是 DuplicateKeyException，而 OrderService 把它翻译成"订单号已存在"——
        // 客户端会拿着一个正确的订单号反复改、永远失败。这条属于请求数据有误，该在领域层回 400。
        Set<String> names = new HashSet<>();
        for (OrderItem item : items) {
            if (!names.add(item.productName())) {
                throw new IllegalArgumentException("同一订单里商品名不能重复：" + item.productName());
            }
        }
        BigDecimal expected = totalOf(items);
        if (amount == null) {
            amount = expected;
        }
        if (amount.compareTo(expected) != 0) {
            throw new IllegalArgumentException("amount 与订单行合计不一致：" + amount + " != " + expected);
        }
        // 数量与单价都合法、乘起来却可能超出列精度（例：2000000000 × 9999.99）。
        // 不在这里拦，就是 MySQL 的 "Out of range value" 一路冒到兜底，变成 500
        if (amount.compareTo(MAX_AMOUNT) > 0) {
            throw new IllegalArgumentException("订单金额不能超过 " + MAX_AMOUNT + "，实际 " + amount);
        }
        if (status == null) {
            status = OrderStatus.CREATED;
        }
    }

    public static BigDecimal totalOf(List<OrderItem> items) {
        return items.stream()
                .map(OrderItem::subtotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * 新建订单，金额由订单行算出，不信任调用方传的值。
     *
     * <p>这里传 {@code amount = null} 而不是 {@code totalOf(items)}：后者是构造器的实参，
     * 会先于构造器的校验求值，items 为 null 时抛出去的是 {@code totalOf} 里的 NPE，
     * 上层拿不到“订单行不能为空”这个可读原因。构造器内部本来就会用订单行算金额。
     */
    public static Order create(String orderNo, Long userId, Long companyId, List<OrderItem> items) {
        return new Order(null, orderNo, userId, companyId, null, OrderStatus.CREATED,
                items, Instant.now(), null);
    }

    public boolean isCancelled() {
        return status == OrderStatus.CANCELLED;
    }

    /**
     * 取消订单。已取消的订单再次取消是幂等的，不做状态跳转。
     */
    public Order cancel() {
        if (isCancelled()) {
            return this;
        }
        return new Order(id, orderNo, userId, companyId, amount, OrderStatus.CANCELLED,
                items, createdAt, version);
    }
}
