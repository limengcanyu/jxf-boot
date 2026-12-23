package org.asura.liteflow.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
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

    /** 金额零点：scale 必须与其它金额一致，否则没走折扣时序列化出 {@code 0} 而不是 {@code 0.00} */
    private static final BigDecimal ZERO_MONEY = new BigDecimal("0.00");

    /** 入参：订单号（服务端生成）、商品、数量、是否 VIP、优惠券码 */
    private final String orderNo;
    private final String skuId;
    private final int quantity;
    private final boolean vip;
    private final String couponCode;

    /** 由 price 组件写入。金额一律两位小数，见 {@link #money} */
    private BigDecimal originalAmount = ZERO_MONEY;
    /** 由 vipDiscount / coupon 组件写入 */
    private BigDecimal discountAmount = ZERO_MONEY;
    /** 由 vipDiscount / coupon 组件写入 */
    private BigDecimal payableAmount = ZERO_MONEY;
    /** 由 stock 组件写入，rollback 时读它决定要不要还库存 */
    private boolean stockDeducted;
    /**
     * 由 payment 组件在收款成功后写入。rollback 看到的它如果是 {@code true}，
     * 说明钱已经收了，库存<b>不许</b>再还回去——否则会出现"钱收了、货却放出去"。
     */
    private boolean paid;
    private String skuName;

    private final List<String> executedNodes = new CopyOnWriteArrayList<>();

    /** 支付之后才发生的旁路动作（通知、上报）失败记录：不影响成单，但要留痕可重试。 */
    private final List<String> bypassFailures = new CopyOnWriteArrayList<>();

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
        this.originalAmount = money(originalAmount);
        this.payableAmount = this.originalAmount;
    }

    public BigDecimal getDiscountAmount() {
        return discountAmount;
    }

    /**
     * 折扣按"在应付金额上继续减"累加，最后不会小于 0。
     */
    public void applyDiscount(BigDecimal discount) {
        this.discountAmount = money(this.discountAmount.add(money(discount)));
        this.payableAmount = money(this.originalAmount.subtract(this.discountAmount).max(BigDecimal.ZERO));
    }

    /** 金额只允许两位小数：同一个响应里三个金额字段的 scale 必须一致 */
    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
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

    public boolean isPaid() {
        return paid;
    }

    public void markPaid() {
        this.paid = true;
    }

    /**
     * 旁路动作失败：记下节点 id，不抛异常。用 {@link CopyOnWriteArrayList} 是因为
     * {@code WHEN} 里的多个旁路节点是并行执行的。
     */
    public void markBypassFailed(String nodeId) {
        bypassFailures.add(nodeId);
    }

    public List<String> getBypassFailures() {
        return List.copyOf(bypassFailures);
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