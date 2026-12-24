package org.asura.ddd.structure.inventory.infrastructure.persistence.converter;

import org.asura.ddd.structure.inventory.domain.model.Inventory;
import org.asura.ddd.structure.inventory.infrastructure.persistence.InventoryEntity;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** 库存与表记录的互转：字段一个都不能漏，漏了就是线上价格/库存对不上。 */
class InventoryConverterTest {

    @Test
    void toDomainCopiesEveryField() {
        InventoryEntity entity = new InventoryEntity();
        entity.setId("i1");
        entity.setProductId("p1");
        entity.setProductName("机械键盘");
        entity.setUnitPrice(new BigDecimal("399.00"));
        entity.setQuantity(5);
        entity.setReservedQuantity(2);
        entity.setVersion(3L);
        entity.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        entity.setUpdatedAt(Instant.parse("2026-01-02T00:00:00Z"));

        Inventory inventory = InventoryConverter.toDomain(entity);

        assertThat(inventory.id()).isEqualTo("i1");
        assertThat(inventory.productId()).isEqualTo("p1");
        assertThat(inventory.productName()).isEqualTo("机械键盘");
        assertThat(inventory.unitPrice()).isEqualByComparingTo("399.00");
        assertThat(inventory.quantity()).isEqualTo(5);
        assertThat(inventory.reservedQuantity()).isEqualTo(2);
        assertThat(inventory.available()).isEqualTo(3);
        assertThat(inventory.createdAt()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
        assertThat(inventory.updatedAt()).isEqualTo(Instant.parse("2026-01-02T00:00:00Z"));
    }

    @Test
    void toNewEntityStartsAtVersionOneAndCopiesState() {
        Inventory inventory = Inventory.reconstruct("i1", "p1", "机械键盘", new BigDecimal("399.00"),
                5, 2, Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-01-01T00:00:00Z"));

        InventoryEntity entity = InventoryConverter.toNewEntity(inventory);

        assertThat(entity.getId()).isEqualTo("i1");
        assertThat(entity.getVersion()).isEqualTo(1L);
        assertThat(entity.getQuantity()).isEqualTo(5);
        assertThat(entity.getReservedQuantity()).isEqualTo(2);
        assertThat(entity.getProductId()).isEqualTo("p1");
    }

    @Test
    void copyOverwritesMutableFieldsButKeepsIdentity() {
        InventoryEntity entity = new InventoryEntity();
        entity.setId("i1");
        entity.setVersion(4L);
        Inventory inventory = Inventory.reconstruct("i1", "p2", "显示器", new BigDecimal("1299.00"),
                1, 0, Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-02-01T00:00:00Z"));

        InventoryConverter.copy(inventory, entity);

        assertThat(entity.getId()).isEqualTo("i1");
        assertThat(entity.getVersion()).isEqualTo(4L);
        assertThat(entity.getProductId()).isEqualTo("p2");
        assertThat(entity.getProductName()).isEqualTo("显示器");
        assertThat(entity.getUnitPrice()).isEqualByComparingTo("1299.00");
        assertThat(entity.getCreatedAt()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
        assertThat(entity.getUpdatedAt()).isEqualTo(Instant.parse("2026-02-01T00:00:00Z"));
    }
}