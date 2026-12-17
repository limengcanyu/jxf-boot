package org.asura.liteflow.service;

import org.asura.liteflow.domain.StockItem;
import org.asura.liteflow.exception.InsufficientStockException;
import org.asura.liteflow.exception.InvalidOrderException;
import org.asura.liteflow.persist.InMemoryStockRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StockServiceTest {

    private InMemoryStockRepository repository;
    private StockService stockService;

    @BeforeEach
    void setUp() {
        repository = new InMemoryStockRepository();
        stockService = new StockService(repository);
    }

    @Test
    @DisplayName("查不到商品是参数错误（400），不是库存不足（409）")
    void unknownSkuIsBadRequest() {
        assertThatThrownBy(() -> stockService.requireStock("SKU-404"))
                .isInstanceOf(InvalidOrderException.class)
                .hasMessageContaining("SKU-404");
    }

    @Test
    @DisplayName("库存不足要把需要多少、还剩多少一起带出来：只报\"库存不足\"查不出问题")
    void insufficientCarriesNumbers() {
        assertThatThrownBy(() -> stockService.deduct("SKU-3", 2))
                .isInstanceOfSatisfying(InsufficientStockException.class, ex -> {
                    assertThat(ex.getSkuId()).isEqualTo("SKU-3");
                    assertThat(ex.getRequired()).isEqualTo(2);
                    assertThat(ex.getAvailable()).isZero();
                });
    }

    @Test
    @DisplayName("数量为 0 或负数直接拒绝：底层是 available - quantity，负数量会把库存加回去")
    void rejectsNonPositiveQuantity() {
        assertThatThrownBy(() -> stockService.deduct("SKU-1", 0))
                .isInstanceOf(InvalidOrderException.class)
                .hasMessageContaining("大于 0");
        assertThatThrownBy(() -> stockService.deduct("SKU-1", -5))
                .isInstanceOf(InvalidOrderException.class);

        assertThat(repository.find("SKU-1").orElseThrow().available()).isEqualTo(10);
    }

    @Test
    @DisplayName("扣减成功返回扣之前的快照（里面有单价，计价还要用）")
    void deductReturnsItemBeforeChange() {
        StockItem item = stockService.deduct("SKU-1", 4);

        assertThat(item.available()).isEqualTo(10);
        assertThat(repository.find("SKU-1").orElseThrow().available()).isEqualTo(6);
    }

    @Test
    @DisplayName("回滚调到底层仓储，数量加回去")
    void restoreDelegates() {
        stockService.deduct("SKU-1", 2);

        stockService.restore("SKU-1", 2);

        assertThat(repository.find("SKU-1").orElseThrow().available()).isEqualTo(10);
    }
}
