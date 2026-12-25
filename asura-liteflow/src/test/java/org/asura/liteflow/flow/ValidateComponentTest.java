package org.asura.liteflow.flow;

import org.asura.liteflow.domain.OrderContext;
import org.asura.liteflow.exception.InvalidOrderException;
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
 * 校验节点：只判"能不能下单"，数量上下限与商品是否存在。
 * 节点取上下文靠 LiteFlow 的 Slot，单测里 spy 后直接塞一个上下文进去。
 */
class ValidateComponentTest {

    private StockService stockService;
    private ValidateComponent component;

    @BeforeEach
    void setUp() {
        stockService = new StockService(new InMemoryStockRepository());
        component = spy(new ValidateComponent(stockService));
    }

    private void withContext(OrderContext context) {
        doReturn(context).when(component).getContextBean(OrderContext.class);
    }

    @Test
    @DisplayName("正常下单：校验通过并把商品名带回上下文（通知与审计要用）")
    void validOrderPasses() {
        OrderContext context = new OrderContext("SO-1", "SKU-1", 2, false, null);
        withContext(context);

        component.process();

        assertThat(context.getSkuName()).isEqualTo("机械键盘");
        assertThat(context.getExecutedNodes()).containsExactly("validate");
    }

    @Test
    @DisplayName("数量必须大于 0：0 和负数都是 400")
    void quantityMustBePositive() {
        for (int bad : new int[]{0, -1}) {
            OrderContext context = new OrderContext("SO-1", "SKU-1", bad, false, null);
            withContext(context);

            assertThatThrownBy(() -> component.process())
                    .isInstanceOf(InvalidOrderException.class)
                    .hasMessageContaining("必须大于 0");
        }
    }

    @Test
    @DisplayName("99 件是合法的上限：不动 stock 上限、也不报错")
    void quantityAtUpperBoundIsAccepted() {
        OrderContext context = new OrderContext("SO-1", "SKU-1", 99, false, null);
        withContext(context);

        component.process();

        assertThat(context.getExecutedNodes()).containsExactly("validate");
    }

    @Test
    @DisplayName("单笔上限 99：100 件直接拒，不让它走到扣库存")
    void quantityHasUpperBound() {
        OrderContext context = new OrderContext("SO-1", "SKU-1", 100, false, null);
        withContext(context);

        assertThatThrownBy(() -> component.process())
                .isInstanceOf(InvalidOrderException.class)
                .hasMessageContaining("99");

        assertThat(context.getExecutedNodes()).isEmpty();
    }

    @Test
    @DisplayName("商品不存在时报参数错误，不是库存不足")
    void unknownSkuIsBadRequest() {
        OrderContext context = new OrderContext("SO-1", "SKU-404", 1, false, null);
        withContext(context);

        assertThatThrownBy(() -> component.process())
                .isInstanceOf(InvalidOrderException.class)
                .hasMessageContaining("SKU-404");
    }
}
