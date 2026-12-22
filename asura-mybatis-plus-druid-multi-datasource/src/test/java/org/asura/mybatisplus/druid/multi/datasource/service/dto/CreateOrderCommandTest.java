package org.asura.mybatisplus.druid.multi.datasource.service.dto;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import org.asura.mybatisplus.druid.multi.datasource.domain.OrderItem;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CreateOrderCommandTest {

    private static final List<OrderItem> ITEMS =
            List.of(new OrderItem("机械键盘", 1, new BigDecimal("199.00")));

    @Test
    @DisplayName("合法命令原样保存，items 做防御性拷贝")
    void copiesItemsDefensively() {
        List<OrderItem> mutable = new ArrayList<>(ITEMS);
        CreateOrderCommand command = new CreateOrderCommand("SO-1", 1L, 2L, mutable);

        mutable.clear();

        assertThat(command.items()).hasSize(1);
        assertThatThrownBy(() -> command.items().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("orderNo 去掉首尾空白：\" SO-1 \" 与 \"SO-1\" 是同一个单号")
    void trimsOrderNo() {
        assertThat(new CreateOrderCommand("  SO-1  ", 1L, 1L, ITEMS).orderNo()).isEqualTo("SO-1");
        assertThat(new CreateOrderCommand("\tSO-1\n", 1L, 1L, ITEMS).orderNo()).isEqualTo("SO-1");
        // 中间空格是业务的一部分，不动
        assertThat(new CreateOrderCommand(" SO 1 ", 1L, 1L, ITEMS).orderNo()).isEqualTo("SO 1");
    }

    @Test
    @DisplayName("orderNo 为空拒绝")
    void rejectsBlankOrderNo() {
        assertThatThrownBy(() -> new CreateOrderCommand(null, 1L, 2L, ITEMS))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("orderNo");
        assertThatThrownBy(() -> new CreateOrderCommand(" ", 1L, 2L, ITEMS))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("orderNo");
    }

    @Test
    @DisplayName("userId/companyId 为 null 拒绝")
    void rejectsNullIds() {
        assertThatThrownBy(() -> new CreateOrderCommand("SO-1", null, 2L, ITEMS))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("userId");
        assertThatThrownBy(() -> new CreateOrderCommand("SO-1", 1L, null, ITEMS))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("userId");
    }

    @Test
    @DisplayName("订单行为空拒绝")
    void rejectsEmptyItems() {
        assertThatThrownBy(() -> new CreateOrderCommand("SO-1", 1L, 2L, List.of()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("items");
        assertThatThrownBy(() -> new CreateOrderCommand("SO-1", 1L, 2L, null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("items");
    }

}