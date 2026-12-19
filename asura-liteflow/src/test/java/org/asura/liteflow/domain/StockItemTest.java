package org.asura.liteflow.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class StockItemTest {

    @Test
    @DisplayName("改库存返回新对象：record 不可变，原地改会让并发扣减互相覆盖")
    void withAvailableReturnsNewInstance() {
        StockItem item = new StockItem("SKU-1", "机械键盘", new BigDecimal("100.00"), 10);

        StockItem after = item.withAvailable(7);

        assertThat(item.available()).isEqualTo(10);
        assertThat(after.available()).isEqualTo(7);
        assertThat(after.skuId()).isEqualTo("SKU-1");
        assertThat(after.unitPrice()).isEqualByComparingTo("100.00");
    }
}
