package org.asura.liteflow;

import org.asura.liteflow.domain.PlaceOrderResult;
import org.asura.liteflow.persist.InMemoryStockRepository;
import org.asura.liteflow.service.OrderFlowService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 旁路节点失败的链路行为：{@code demo.notify.fail=true} 让通知网关必挂。
 *
 * <p>这是 {@code WHEN(notify, audit)} 放在支付之后唯一说得通的前提——通知失败不能把整条链判失败，
 * 否则 LiteFlow 会逆序回滚库存：钱收了、货也被放回去了。用独立上下文（改启动参数）验证，
 * 因为它要动的是"链跑完之后订单还算不算成功"。</p>
 */
@SpringBootTest(properties = "demo.notify.fail=true")
class NotifyFailureIT {

    @Autowired
    private OrderFlowService orderFlowService;

    @Autowired
    private InMemoryStockRepository stockRepository;

    @BeforeEach
    void resetStock() {
        stockRepository.reset();
    }

    @Test
    @DisplayName("通知网关不可达：订单照样成立，库存保持已扣，失败节点回传给调用方（是降级不是跳过）")
    void notifyFailureKeepsOrderAndStock() {
        PlaceOrderResult result = orderFlowService.place("SKU-1", 2, false, null);

        assertThat(result.payableAmount()).isEqualByComparingTo("200.00");
        assertThat(result.executedNodes()).contains("notify", "audit");
        // 200 之外还要有痕迹：只有服务器日志知道"没发出去"等于没留痕
        assertThat(result.bypassFailures()).containsExactly("notify");
        assertThat(stockRepository.find("SKU-1").orElseThrow().available()).isEqualTo(8);
    }
}