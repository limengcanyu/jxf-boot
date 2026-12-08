package org.asura.ddd.structure.inventory;

import org.asura.ddd.structure.inventory.domain.exception.InsufficientStockException;
import org.asura.ddd.structure.inventory.domain.model.Inventory;
import org.asura.ddd.structure.shared.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 库存聚合的规则：占用、释放、确认发货三个动作必须互相配套，
 * 否则线上会出现"订单取消了但库存没退"这类账对不上的问题。
 */
class InventoryTest {

    @Test
    void reserveReducesAvailableButNotStock() {
        Inventory inventory = inventory(5);

        inventory.reserve(2);

        assertThat(inventory.quantity()).isEqualTo(5);
        assertThat(inventory.reservedQuantity()).isEqualTo(2);
        assertThat(inventory.available()).isEqualTo(3);
    }

    @Test
    void reserveBeyondAvailableIsRejected() {
        Inventory inventory = inventory(1);

        assertThatThrownBy(() -> inventory.reserve(2))
                .isInstanceOf(InsufficientStockException.class)
                .hasMessageContaining("需要 2")
                .hasMessageContaining("可用 1");
        assertThat(inventory.reservedQuantity()).isZero();
    }

    @Test
    void confirmShipmentMovesReservedToDeducted() {
        Inventory inventory = inventory(5);
        inventory.reserve(2);

        inventory.confirmShipment(2);

        assertThat(inventory.quantity()).isEqualTo(3);
        assertThat(inventory.reservedQuantity()).isZero();
    }

    @Test
    void releaseGivesReservationBack() {
        Inventory inventory = inventory(5);
        inventory.reserve(2);

        inventory.release(2);

        assertThat(inventory.reservedQuantity()).isZero();
        assertThat(inventory.available()).isEqualTo(5);
    }

    @Test
    void releasingMoreThanReservedIsRejected() {
        Inventory inventory = inventory(5);
        inventory.reserve(1);

        assertThatThrownBy(() -> inventory.release(2))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("超过已占用");
    }

    @Test
    void zeroAmountIsRejected() {
        Inventory inventory = inventory(5);

        assertThatThrownBy(() -> inventory.restock(0))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("必须为正数");
    }

    private Inventory inventory(int quantity) {
        return Inventory.create("p1", "机械键盘", new BigDecimal("399.00"), quantity);
    }
}
