package org.asura.modulith.structure.inventory;

import org.asura.modulith.structure.inventory.dto.ProductStockView;
import org.asura.modulith.structure.shared.exception.ProductNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 库存扣减的业务判断。
 *
 * <p>关键取舍：库存不足、商品不存在、数量非法都是<b>正常业务结果</b>，必须返回
 * {@code reserved=false} + 失败原因，让调用方发"没锁定"事件把订单收口；
 * 抛异常会被事件监听器当成技术故障留在注册表里，订单永远停在 PENDING。
 */
class InventoryServiceTest {

    private final InventoryRepository repository = mock(InventoryRepository.class);
    private final InventoryService service = new InventoryService(repository);

    @Test
    @DisplayName("扣减成功返回 reserved=true 与本单数量，不带失败原因")
    void reserveSucceeds() {
        when(repository.decrease(1L, 3)).thenReturn(1);

        StockReservation result = service.tryReserve(1L, 3);

        assertThat(result.reserved()).isTrue();
        assertThat(result.available()).isEqualTo(3);
        assertThat(result.cause()).isNull();
    }

    @Test
    @DisplayName("库存不够：返回剩余可用数量与原因，不抛异常")
    void reserveFailsWithAvailable() {
        when(repository.decrease(1L, 9)).thenReturn(0);
        when(repository.findStock(1L)).thenReturn(Optional.of(2));

        StockReservation result = service.tryReserve(1L, 9);

        assertThat(result.reserved()).isFalse();
        assertThat(result.available()).isEqualTo(2);
        assertThat(result.cause()).isEqualTo("库存不足");
    }

    @Test
    @DisplayName("数量非正：服务层先挡住，不发起注定影响 0 行的 UPDATE")
    void nonPositiveQuantityIsRejectedWithoutTouchingTheDatabase() {
        StockReservation result = service.tryReserve(1L, -5);

        assertThat(result.reserved()).isFalse();
        assertThat(result.available()).isZero();
        assertThat(result.cause())
                .as("拒因不能说成库存不足，否则订单里会出现“需要 -5，可用 3”这种没法读的话")
                .isEqualTo("数量非法");
        verify(repository, never()).decrease(anyLong(), anyInt());
        verify(repository, never()).findStock(anyLong());
    }

    @Test
    @DisplayName("扣减失败且商品不存在：同样是业务结果，原因写“商品不存在”")
    void reserveMissingProductIsBusinessResultNotException() {
        when(repository.decrease(99L, 1)).thenReturn(0);
        when(repository.findStock(99L)).thenReturn(Optional.empty());

        StockReservation result = service.tryReserve(99L, 1);

        assertThat(result.reserved()).isFalse();
        assertThat(result.available()).isZero();
        assertThat(result.cause()).isEqualTo("商品不存在");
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