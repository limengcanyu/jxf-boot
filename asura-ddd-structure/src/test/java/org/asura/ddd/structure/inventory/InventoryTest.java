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

    @Test
    void everyMutationRejectsNonPositiveAmount() {
        Inventory inventory = inventory(5);

        // 数量 <= 0 必须在三个入口都挡住：负数会反向改数字（reserve(-1) 等于凭空放出库存），
        // 0 则是无意义的空写。只测 restock 一条的话，另外三个入口删掉校验也照样绿。
        assertThatThrownBy(() -> inventory.reserve(0))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("必须为正数");
        assertThatThrownBy(() -> inventory.release(-1))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("必须为正数");
        assertThatThrownBy(() -> inventory.confirmShipment(0))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("必须为正数");
    }

    @Test
    void reserveExactlyAvailableSucceeds() {
        Inventory inventory = inventory(5);
        inventory.reserve(2);

        // 可用量 3：占用 3 必须成功（边界是「不够才拒」，不是「必须留一件」）
        inventory.reserve(3);

        assertThat(inventory.available()).isZero();
        assertThat(inventory.reservedQuantity()).isEqualTo(5);
    }

    @Test
    void createAcceptsZeroPriceAndZeroStock() {
        Inventory inventory = Inventory.create("p1", "赠品", BigDecimal.ZERO, 0);

        assertThat(inventory.unitPrice()).isEqualByComparingTo("0");
        assertThat(inventory.quantity()).isZero();
        assertThat(inventory.available()).isZero();
    }

    @Test
    void createRejectsBadFields() {
        assertThatThrownBy(() -> Inventory.create(" ", "机械键盘", BigDecimal.ONE, 1))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("商品 ID 不能为空");
        assertThatThrownBy(() -> Inventory.create("p1", " ", BigDecimal.ONE, 1))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("商品名称不能为空");
        assertThatThrownBy(() -> Inventory.create("p1", "机械键盘", null, 1))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("单价不能为负数");
        assertThatThrownBy(() -> Inventory.create("p1", "机械键盘", new BigDecimal("-0.01"), 1))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("单价不能为负数");
        assertThatThrownBy(() -> Inventory.create("p1", "机械键盘", BigDecimal.ONE, -1))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("初始库存不能为负数");
    }

    @Test
    void restockAddsToQuantityAndLeavesReservation() {
        Inventory inventory = inventory(5);
        inventory.reserve(2);

        inventory.restock(3);

        assertThat(inventory.quantity()).isEqualTo(8);
        assertThat(inventory.reservedQuantity()).isEqualTo(2);
        assertThat(inventory.available()).isEqualTo(6);
    }

    @Test
    void confirmShipmentCannotExceedReserved() {
        Inventory inventory = inventory(5);
        inventory.reserve(1);

        assertThatThrownBy(() -> inventory.confirmShipment(2))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("确认数量超过已占用");
    }

    @Test
    void reconstructKeepsAllFields() {
        Inventory inventory = Inventory.reconstruct("i1", "p1", "机械键盘", new BigDecimal("399.00"),
                10, 3, java.time.Instant.parse("2026-01-01T00:00:00Z"),
                java.time.Instant.parse("2026-01-02T00:00:00Z"));

        assertThat(inventory.id()).isEqualTo("i1");
        assertThat(inventory.quantity()).isEqualTo(10);
        assertThat(inventory.reservedQuantity()).isEqualTo(3);
        assertThat(inventory.available()).isEqualTo(7);
        assertThat(inventory.createdAt()).isBefore(inventory.updatedAt());
    }

    @Test
    void createRejectsNullFields() {
        assertThatThrownBy(() -> Inventory.create(null, "机械键盘", new BigDecimal("399.00"), 1))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("商品 ID");
        assertThatThrownBy(() -> Inventory.create("p1", null, new BigDecimal("399.00"), 1))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("商品名称");
        assertThatThrownBy(() -> Inventory.create("p1", "机械键盘", null, 1))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("单价");
    }

    private Inventory inventory(int quantity) {
        return Inventory.create("p1", "机械键盘", new BigDecimal("399.00"), quantity);
    }
}
