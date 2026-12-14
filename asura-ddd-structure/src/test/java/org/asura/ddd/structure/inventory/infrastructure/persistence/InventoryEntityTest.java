package org.asura.ddd.structure.inventory.infrastructure.persistence;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** 表映射对象：字段与列名一一对应，读写都要通。 */
class InventoryEntityTest {

    @Test
    void accessorsRoundTripEveryColumn() {
        InventoryEntity entity = new InventoryEntity();
        Instant now = Instant.parse("2026-01-01T00:00:00Z");

        entity.setId("i1");
        entity.setProductId("p1");
        entity.setProductName("机械键盘");
        entity.setUnitPrice(new BigDecimal("399.00"));
        entity.setQuantity(5);
        entity.setReservedQuantity(2);
        entity.setVersion(1L);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);

        assertThat(entity.getId()).isEqualTo("i1");
        assertThat(entity.getProductId()).isEqualTo("p1");
        assertThat(entity.getProductName()).isEqualTo("机械键盘");
        assertThat(entity.getUnitPrice()).isEqualByComparingTo("399.00");
        assertThat(entity.getQuantity()).isEqualTo(5);
        assertThat(entity.getReservedQuantity()).isEqualTo(2);
        assertThat(entity.getVersion()).isEqualTo(1L);
        assertThat(entity.getCreatedAt()).isEqualTo(now);
        assertThat(entity.getUpdatedAt()).isEqualTo(now);
    }
}