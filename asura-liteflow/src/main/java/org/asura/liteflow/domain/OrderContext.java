package org.asura.liteflow.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * LiteFlow 上下文：一条链上所有组件共享的唯一数据载体。
 * <p>
 * 两条约定：
 * <ol>
 *   <li>入参字段 {@code final}，组件只能读；计算结果才允许写，谁写什么在字段注释里写清楚；</li>
 *   <li>{@code executedNodes} 用 {@link CopyOnWriteArrayList}——{@code WHEN} 里的节点是真并行，
 *       普通 ArrayList 会丢记录甚至抛 {@code ArrayIndexOutOfBoundsException}。</li>
 * </ol>
 */
public class OrderContext {

    /** 入参：订单号（服务端生成）、商品、数量、是否 VIP、优惠券码 */
    private final String orderNo;
    private final String skuId;
    private final int quantity;
    private final boolean vip;
    private final String couponCode;

    /** 由 price 组件写入 */
    private BigDecimal originalAmount = BigDecimal.ZERO;
    /** 由 vipDiscount / coupon 组件写入 */
    private BigDecimal discountAmount = BigDecimal.ZERO;
    /** 由 vipDiscount / coupon 组件写入 */
    private BigDecimal payableAmount = BigDecimal.ZERO;
    /** 由 stock 组件写入，rollback 时读它决定要不要还库存 */
    private boolean stockDeducted;
    private String skuName;

    private final List<String> executedNodes = new CopyOnWriteArrayList<>();

    public OrderContext(String orderNo, String skuId, int quantity, boolean vip, String couponCode) {
        this.orderNo = orderNo;
        this.skuId = skuId;
        this.quantity = quantity;
        this.vip = vip;
        this.couponCode = couponCode;
    }

    public void markExecuted(String nodeId) {
        executedNodes.add(nodeId);
    }

    public String getOrderNo() {
        return orderNo;
    }

    public String getSkuId() {
        return skuId;
    }

    public int getQuantity() {
        return quantity;
    }

    public boolean isVip() {
        return vip;
    }

    public String getCouponCode() {
        return couponCode;
    }

    public BigDecimal getOriginalAmount() {
        return originalAmount;
    }

    public void setOriginalAmount(BigDecimal originalAmount) {
        this.originalAmount = originalAmount;
        this.payableAmount = originalAmount;
    }

    public BigDecimal getDiscountAmount() {
        return discountAmount;
    }

    /**
     * 折扣按"在应付金额上继续减"累加，最后不会小于 0。
     */
    public void applyDiscount(BigDecimal discount) {
        this.discountAmount = this.discountAmount.add(discount);
        this.payableAmount = this.originalAmount.subtract(this.discountAmount).max(BigDecimal.ZERO);
    }

    public BigDecimal getPayableAmount() {
        return payableAmount;
    }

    public boolean isStockDeducted() {
        return stockDeducted;
    }

    public void setStockDeducted(boolean stockDeducted) {
        this.stockDeducted = stockDeducted;
    }

    public String getSkuName() {
        return skuName;
    }

    public void setSkuName(String skuName) {
        this.skuName = skuName;
    }

    public List<String> getExecutedNodes() {
        return List.copyOf(executedNodes);
    }
}