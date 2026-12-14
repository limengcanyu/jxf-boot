package org.asura.liteflow.flow;

import org.asura.liteflow.domain.OrderContext;
import org.asura.liteflow.exception.InvalidOrderException;
import org.asura.liteflow.persist.InMemoryStockRepository;
import org.asura.liteflow.service.PricingService;
import org.asura.liteflow.service.StockService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;

class PriceComponentTest {

    private StockService stockService;
    private PriceComponent component;

    @BeforeEach
    void setUp() {
        stockService = new StockService(new InMemoryStockRepository());
        component = spy(new PriceComponent(new PricingService(), stockService));
    }

    @Test
    @DisplayName("原价 = 单价 × 数量，并同时写成应付初始值")
    void computesOriginalAndSeedsPayable() {
        OrderContext context = new OrderContext("SO-1", "SKU-1", 3, false, null);
        doReturn(context).when(component).getContextBean(OrderContext.class);

        component.process();

        assertThat(context.getOriginalAmount()).isEqualByComparingTo("300.00");
        assertThat(context.getPayableAmount()).isEqualByComparingTo("300.00");
        assertThat(context.getExecutedNodes()).containsExactly("price");
    }

    @Test
    @DisplayName("商品在计价时消失也要报错，不能算出 0 元订单")
    void unknownSkuFails() {
        OrderContext context = new OrderContext("SO-1", "SKU-404", 1, false, null);
        doReturn(context).when(component).getContextBean(OrderContext.class);

        assertThatThrownBy(() -> component.process())
                .isInstanceOf(InvalidOrderException.class);
    }
}
