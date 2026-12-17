package org.asura.liteflow.flow;

import org.asura.liteflow.domain.OrderContext;
import org.asura.liteflow.exception.InsufficientStockException;
import org.asura.liteflow.persist.InMemoryStockRepository;
import org.asura.liteflow.service.StockService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;

/**
 * 扣库存是链上第一个有副作用的节点，所以两边都要测：
 * 成功时打标记（回滚要靠它），失败时不打标记。
 */
class StockComponentTest {

    private InMemoryStockRepository repository;
    private StockComponent component;

    @BeforeEach
    void setUp() {
        repository = new InMemoryStockRepository();
        component = spy(new StockComponent(new StockService(repository)));
    }

    private void withContext(OrderContext context) {
        doReturn(context).when(component).getContextBean(OrderContext.class);
    }

    @Test
    @DisplayName("扣减成功：库存真的少了，上下文标记为已扣")
    void deductMarksContext() {
        OrderContext context = new OrderContext("SO-1", "SKU-1", 3, false, null);
        withContext(context);

        component.process();

        assertThat(repository.find("SKU-1").orElseThrow().available()).isEqualTo(7);
        assertThat(context.isStockDeducted()).isTrue();
        assertThat(context.getExecutedNodes()).containsExactly("stock");
    }

    @Test
    @DisplayName("库存不足直接抛，不能留下\"已扣\"标记（否则回滚会凭空加库存）")
    void insufficientDoesNotMark() {
        OrderContext context = new OrderContext("SO-1", "SKU-3", 1, false, null);
        withContext(context);

        assertThatThrownBy(() -> component.process())
                .isInstanceOf(InsufficientStockException.class);
        assertThat(context.isStockDeducted()).isFalse();
    }

    @Test
    @DisplayName("回滚把库存还回去，并清掉已扣标记——重复回滚不能还两次")
    void rollbackRestoresOnce() {
        OrderContext context = new OrderContext("SO-1", "SKU-1", 4, false, null);
        withContext(context);
        component.process();

        component.rollback();
        assertThat(repository.find("SKU-1").orElseThrow().available()).isEqualTo(10);
        assertThat(context.isStockDeducted()).isFalse();

        component.rollback();
        assertThat(repository.find("SKU-1").orElseThrow().available()).isEqualTo(10);
    }

    @Test
    @DisplayName("没扣过库存的节点被回滚时什么都不做")
    void rollbackWithoutDeductIsNoop() {
        OrderContext context = new OrderContext("SO-1", "SKU-1", 4, false, null);
        withContext(context);

        component.rollback();

        assertThat(repository.find("SKU-1").orElseThrow().available()).isEqualTo(10);
    }

    @Test
    @DisplayName("已支付之后再回滚：库存不许还，否则钱收了货也放出去了")
    void rollbackIsRefusedAfterPayment() {
        OrderContext context = new OrderContext("SO-1", "SKU-1", 4, false, null);
        withContext(context);
        component.process();
        context.markPaid();

        component.rollback();

        assertThat(repository.find("SKU-1").orElseThrow().available()).isEqualTo(6);
        // 标记仍是 true：确实扣着货，人工核对时一眼能看出这单的货没放
        assertThat(context.isStockDeducted()).isTrue();
    }
}
