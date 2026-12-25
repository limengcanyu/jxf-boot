package org.asura.liteflow.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 订单上下文是整条链的"黑板"，每个节点在上面读改写。
 *
 * <p>最要紧的一条：折扣要能叠加、应付不能为负。节点顺序由 EL 决定，
 * 上下文得保证"谁先写都不出错"。</p>
 */
class OrderContextTest {

    private static OrderContext context() {
        return new OrderContext("SO-1", "SKU-1", 2, false, null);
    }

    @Test
    @DisplayName("设置原价时应付金额一起初始化：后续折扣在此基础上减")
    void originalAmountAlsoSeedsPayable() {
        OrderContext context = context();

        context.setOriginalAmount(new BigDecimal("200.00"));

        assertThat(context.getOriginalAmount()).isEqualByComparingTo("200.00");
        assertThat(context.getPayableAmount()).isEqualByComparingTo("200.00");
        assertThat(context.getDiscountAmount()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("金额 scale 固定两位：没走折扣时也得是 0.00，不能和其它金额字段一个 0 一个 100.00")
    void moneyAlwaysKeepsTwoDecimals() {
        OrderContext context = context();

        context.setOriginalAmount(new BigDecimal("100"));
        context.applyDiscount(BigDecimal.ZERO);

        assertThat(context.getOriginalAmount().toPlainString()).isEqualTo("100.00");
        assertThat(context.getDiscountAmount().toPlainString()).isEqualTo("0.00");
        assertThat(context.getPayableAmount().toPlainString()).isEqualTo("100.00");
    }

    @Test
    @DisplayName("多笔折扣累加，而不是后一笔覆盖前一笔")
    void discountsAccumulate() {
        OrderContext context = context();
        context.setOriginalAmount(new BigDecimal("200.00"));

        context.applyDiscount(new BigDecimal("50.00"));
        context.applyDiscount(new BigDecimal("20.00"));

        assertThat(context.getDiscountAmount()).isEqualByComparingTo("70.00");
        assertThat(context.getPayableAmount()).isEqualByComparingTo("130.00");
    }

    @Test
    @DisplayName("折扣超过原价时应付夹到 0，不能出现负数金额")
    void payableNeverGoesNegative() {
        OrderContext context = context();
        context.setOriginalAmount(new BigDecimal("30.00"));

        context.applyDiscount(new BigDecimal("50.00"));

        assertThat(context.getPayableAmount()).isEqualByComparingTo("0");
        assertThat(context.getPayableAmount().toPlainString()).isEqualTo("0.00");
    }

    @Test
    @DisplayName("执行轨迹是快照：拿到列表的人改不动链路记录")
    void executedNodesIsSnapshot() {
        OrderContext context = context();
        context.markExecuted("validate");
        context.markExecuted("price");

        assertThat(context.getExecutedNodes()).containsExactly("validate", "price");
        assertThatThrownBy(() -> context.getExecutedNodes().add("hack"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("支付与旁路失败是两个独立标记：默认都没发生，旁路失败可多次记录且是快照")
    void paymentAndBypassFlags() {
        OrderContext context = new OrderContext("SO-1", "SKU-1", 1, false, null);

        assertThat(context.isPaid()).isFalse();
        assertThat(context.getBypassFailures()).isEmpty();

        context.markPaid();
        context.markBypassFailed("notify");
        context.markBypassFailed("audit");

        assertThat(context.isPaid()).isTrue();
        assertThat(context.getBypassFailures()).containsExactly("notify", "audit");
        assertThat(context.getBypassFailures()).isNotSameAs(context.getBypassFailures());
    }

    @Test
    @DisplayName("扣减标记默认 false：没扣过库存的订单回滚时不该还库存")
    void stockDeductedDefaultsToFalse() {
        OrderContext context = context();

        assertThat(context.isStockDeducted()).isFalse();
        context.setStockDeducted(true);
        assertThat(context.isStockDeducted()).isTrue();
    }

    @Test
    @DisplayName("下单号原样带出：日志与审计都靠它把一次请求串起来")
    void keepsOrderNo() {
        assertThat(context().getOrderNo()).isEqualTo("SO-1");
    }
}