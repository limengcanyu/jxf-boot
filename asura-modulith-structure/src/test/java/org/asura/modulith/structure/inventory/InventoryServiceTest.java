package org.asura.modulith.structure.inventory;

import org.asura.modulith.structure.inventory.dto.ProductStockView;
import org.asura.modulith.structure.shared.exception.ProductNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 库存扣减的业务判断。
 *
 * <p>关键取舍：库存不足是<b>正常业务结果</b>，必须返回 {@code reserved=false} 让调用方发
 * "库存不足"事件；抛异常会被事件监听器当成故障反复重投。
 */
class InventoryServiceTest {

    private final InventoryRepository repository = mock(InventoryRepository.class);
    private final InventoryService service = new InventoryService(repository);

    @Test
    @DisplayName("扣减成功返回 reserved=true 与本单数量")
    void reserveSucceeds() {
        when(repository.decrease(1L, 3)).thenReturn(1);

        StockReservation result = service.tryReserve(1L, 3);

        assertThat(result.reserved()).isTrue();
        assertThat(result.available()).isEqualTo(3);
    }

    @Test
    @DisplayName("扣减失败返回剩余可用数量，不抛异常")
    void reserveFailsWithAvailable() {
        when(repository.decrease(1L, 9)).thenReturn(0);
        when(repository.findStock(1L)).thenReturn(Optional.of(2));

        StockReservation result = service.tryReserve(1L, 9);

        assertThat(result.reserved()).isFalse();
        assertThat(result.available()).isEqualTo(2);
    }

    @Test
    @DisplayName("数量非正：按库存不足处理，不会让库存反向增加")
    void nonPositiveQuantityIsTreatedAsUnavailable() {
        // 数据库层用 quantity > 0 兜底，这里只保证服务层不会把 0 行更新当成"成功"
        when(repository.decrease(1L, -5)).thenReturn(0);
        when(repository.findStock(1L)).thenReturn(Optional.of(3));

        StockReservation result = service.tryReserve(1L, -5);

        assertThat(result.reserved()).isFalse();
        assertThat(result.available()).isEqualTo(3);
    }

    @Test
    @DisplayName("扣减失败且商品不存在，才是异常情况")
    void reserveMissingProduct() {
        when(repository.decrease(99L, 1)).thenReturn(0);
        when(repository.findStock(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.tryReserve(99L, 1))
                .isInstanceOf(ProductNotFoundException.class);
    }

    @Test
    @DisplayName("查库存返回商品名与数量")
    void requireReturnsView() {
        when(repository.findStock(1L)).thenReturn(Optional.of(5));
        when(repository.findName(1L)).thenReturn(Optional.of("机械键盘"));

        ProductStockView view = service.require(1L);

        assertThat(view.productId()).isEqualTo(1L);
        assertThat(view.name()).isEqualTo("机械键盘");
        assertThat(view.stock()).isEqualTo(5);
    }

    @Test
    @DisplayName("商品不存在时查库存抛 404 对应的异常")
    void requireMissing() {
        when(repository.findStock(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.require(99L))
                .isInstanceOf(ProductNotFoundException.class);
    }

    @Test
    @DisplayName("库存能查到但商品名查不到，同样按商品不存在处理")
    void requireMissingName() {
        when(repository.findStock(1L)).thenReturn(Optional.of(5));
        when(repository.findName(1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.require(1L))
                .isInstanceOf(ProductNotFoundException.class);
    }
}
