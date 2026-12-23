package org.asura.liteflow;

import org.asura.liteflow.domain.PlaceOrderResult;
import org.asura.liteflow.persist.InMemoryStockRepository;
import org.asura.liteflow.service.AuditRecorder;
import org.asura.liteflow.service.OrderFlowService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

/**
 * 审计旁路失败：真实现要写审计表 / 投 MQ，任何一次不可用都可能发生。
 *
 * <p>{@code audit} 与 {@code notify} 同在一个 {@code WHEN} 里、同样跑在支付成功之后。如果审计的异常冒泡，
 * LiteFlow 会把整条链判失败并逆序回滚：{@code StockComponent.rollback()} 因为 {@code paid=true} 拒绝还库存，
 * 接口却返回 500——钱收了、货发了、调用方以为失败。所以这里必须钉住：审计挂了，订单照成、库存不放回。</p>
 */
@SpringBootTest
class AuditFailureIT {

    @MockitoBean
    private AuditRecorder auditRecorder;

    @Autowired
    private OrderFlowService orderFlowService;

    @Autowired
    private InMemoryStockRepository stockRepository;

    @BeforeEach
    void resetStock() {
        stockRepository.reset();
    }

    @Test
    @DisplayName("审计写不进去：订单照样成立、库存保持已扣、失败节点回传给调用方")
    void auditFailureKeepsOrderAndStock() {
        doThrow(new IllegalStateException("审计表不可写")).when(auditRecorder).record(any());

        PlaceOrderResult result = orderFlowService.place("SKU-1", 2, false, null);

        assertThat(result.payableAmount()).isEqualByComparingTo("200.00");
        assertThat(result.executedNodes()).contains("notify", "audit");
        assertThat(result.bypassFailures()).containsExactly("audit");
        assertThat(stockRepository.find("SKU-1").orElseThrow().available()).isEqualTo(8);
    }
}
