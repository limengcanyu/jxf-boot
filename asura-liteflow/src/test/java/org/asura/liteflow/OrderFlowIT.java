package org.asura.liteflow;

import org.asura.liteflow.domain.PlaceOrderResult;
import org.asura.liteflow.persist.InMemoryStockRepository;
import org.asura.liteflow.service.OrderFlowService;
import org.asura.liteflow.exception.InsufficientStockException;
import org.asura.liteflow.exception.InvalidOrderException;
import org.asura.liteflow.exception.PaymentRejectedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 链路行为测试：断言"跑了哪些节点、算出了什么金额、失败后数据是否回滚"，
 * 而不是"没有抛异常"。SKU-1 100 元 / 库存 10，SKU-2 3999 元 / 库存 3，SKU-3 50 元 / 库存 0。
 */
@SpringBootTest
class OrderFlowIT {

    @Autowired
    private OrderFlowService orderFlowService;

    @Autowired
    private InMemoryStockRepository stockRepository;

    @BeforeEach
    void resetStock() {
        stockRepository.reset();
    }

    @Test
    @DisplayName("普通下单：串行节点按规则文件顺序执行，并行收尾两个节点都跑到")
    void normalOrderWalksExpectedNodes() {
        PlaceOrderResult result = orderFlowService.place("SKU-1", 2, false, null);

        assertThat(result.originalAmount()).isEqualByComparingTo("200.00");
        assertThat(result.discountAmount()).isEqualByComparingTo("0");
        assertThat(result.payableAmount()).isEqualByComparingTo("200.00");
        // 前六个是 THEN 里的串行节点，顺序由规则文件定死；notify 与 audit 在 WHEN 里真并行，
        // 谁先往 executedNodes 里写取决于线程调度——在 Linux runner（多核）上实测会出现 audit 在前，
        // 所以只钉"都跑了、串行段顺序对"，不钉并行段先后。
        assertThat(result.executedNodes())
                .startsWith("validate", "price", "vip", "coupon", "stock", "payment")
                .contains("notify", "audit")
                .hasSize(8);
        assertThat(stockRepository.find("SKU-1").orElseThrow().available()).isEqualTo(8);
    }

    @Test
    @DisplayName("VIP 下单：走 vipDiscount 分支，不执行 coupon")
    void vipOrderTakesVipBranch() {
        PlaceOrderResult result = orderFlowService.place("SKU-1", 2, true, "SAVE50");

        assertThat(result.executedNodes()).contains("vipDiscount").doesNotContain("coupon");
        // 九折优先，不再叠加优惠券：200 - 20 = 180
        assertThat(result.discountAmount()).isEqualByComparingTo("20.00");
        assertThat(result.payableAmount()).isEqualByComparingTo("180.00");
    }

    @Test
    @DisplayName("满门槛的优惠券才生效")
    void couponAppliesOnlyAboveThreshold() {
        PlaceOrderResult below = orderFlowService.place("SKU-1", 2, false, "SAVE50");
        PlaceOrderResult above = orderFlowService.place("SKU-1", 4, false, "SAVE50");

        assertThat(below.discountAmount()).isEqualByComparingTo("0");
        assertThat(above.discountAmount()).isEqualByComparingTo("50.00");
        assertThat(above.payableAmount()).isEqualByComparingTo("350.00");
    }

    @Test
    @DisplayName("库存不足：链在 stock 节点失败，库存不被扣成负数")
    void insufficientStockLeavesStockUntouched() {
        assertThatThrownBy(() -> orderFlowService.place("SKU-3", 1, false, null))
                .isInstanceOf(InsufficientStockException.class)
                .hasMessageContaining("SKU-3");

        assertThat(stockRepository.find("SKU-3").orElseThrow().available()).isZero();
    }

    @Test
    @DisplayName("支付被拒：已扣的库存被 rollback 还回去，下一个订单照样能扣")
    void paymentRejectedRollsBackStock() {
        assertThatThrownBy(() -> orderFlowService.place("SKU-2", 2, false, null))
                .isInstanceOf(PaymentRejectedException.class);

        assertThat(stockRepository.find("SKU-2").orElseThrow().available())
                .as("支付失败后库存必须回到 3")
                .isEqualTo(3);

        PlaceOrderResult retry = orderFlowService.place("SKU-2", 1, false, null);
        assertThat(retry.payableAmount()).isEqualByComparingTo("3999.00");
        assertThat(stockRepository.find("SKU-2").orElseThrow().available()).isEqualTo(2);
    }

    @Test
    @DisplayName("商品不存在：validate 节点就返回 400 语义，不会走到扣库存")
    void unknownSkuRejectedEarly() {
        assertThatThrownBy(() -> orderFlowService.place("SKU-404", 1, false, null))
                .isInstanceOf(InvalidOrderException.class)
                .hasMessageContaining("SKU-404");
    }
}