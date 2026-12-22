package org.asura.mybatisplus.druid.multi.datasource;

import java.math.BigDecimal;
import java.util.List;

import org.asura.mybatisplus.druid.multi.datasource.domain.Order;
import org.asura.mybatisplus.druid.multi.datasource.domain.OrderItem;
import org.asura.mybatisplus.druid.multi.datasource.service.OrderPlacementService;
import org.asura.mybatisplus.druid.multi.datasource.service.OrderService;
import org.asura.mybatisplus.druid.multi.datasource.service.UserService;
import org.asura.mybatisplus.druid.multi.datasource.service.dto.CreateOrderCommand;
import org.asura.mybatisplus.druid.multi.datasource.exception.ConflictException;
import org.asura.mybatisplus.druid.multi.datasource.exception.ResourceNotFoundException;
import org.asura.mybatisplus.druid.multi.datasource.testsupport.AbstractMultiDataSourceIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 跨库下单：成功路径、失败后的补偿、校验失败不产生任何副作用。
 */
@SpringBootTest
class OrderPlacementIT extends AbstractMultiDataSourceIT {

    @DynamicPropertySource
    static void datasources(DynamicPropertyRegistry registry) {
        registerDataSources(registry, "placement");
    }


    @Autowired
    OrderPlacementService placementService;

    @Autowired
    OrderService orderService;

    @Autowired
    UserService userService;

    private static CreateOrderCommand command(String orderNo) {
        return new CreateOrderCommand(orderNo, 1L, 1L, List.of(
                new OrderItem("机械键盘", 1, new BigDecimal("199.00")),
                new OrderItem("鼠标垫", 2, new BigDecimal("30.00"))));
    }

    @Test
    void placeWritesOrderAndBumpsUserCounter() {
        int before = userService.require(1L).orderCount();

        Order order = placementService.place(command("SO-PLACE-1"));

        assertThat(order.id()).isNotNull();
        assertThat(order.amount()).isEqualByComparingTo("259.00");
        assertThat(order.items()).hasSize(2);
        // 订单确实落在订单库，能重新读出来
        assertThat(orderService.require(order.id()).orderNo()).isEqualTo("SO-PLACE-1");
        // 用户库的计数已 +1
        assertThat(userService.require(1L).orderCount()).isEqualTo(before + 1);
    }

    @Test
    void whitespaceCannotBypassOrderNoUniqueness() {
        placementService.place(command("SO-PLACE-WS"));
        int afterFirst = userService.require(1L).orderCount();

        // 不做归一化时这里会成功：uk_t_order_order_no 眼里 " SO-PLACE-WS " 是另一个单号，
        // 同一张单下两次、用户订单数 +2
        assertThatThrownBy(() -> placementService.place(command("  SO-PLACE-WS  ")))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("SO-PLACE-WS");
        assertThat(userService.require(1L).orderCount()).isEqualTo(afterFirst);
    }

    @Test
    void duplicateOrderNoRollsBackUserCounter() {
        placementService.place(command("SO-PLACE-DUP"));
        int afterFirst = userService.require(1L).orderCount();

        assertThatThrownBy(() -> placementService.place(command("SO-PLACE-DUP")))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("SO-PLACE-DUP");

        // 第二次先 +1 再补偿 -1，净变化为 0
        assertThat(userService.require(1L).orderCount()).isEqualTo(afterFirst);
    }

    @Test
    void unknownUserFailsBeforeAnyWrite() {
        int before = userService.require(1L).orderCount();

        assertThatThrownBy(() -> placementService.place(
                new CreateOrderCommand("SO-PLACE-NOUSER", 999L, 1L,
                        List.of(new OrderItem("键盘", 1, BigDecimal.TEN)))))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("用户");

        assertThat(userService.require(1L).orderCount()).isEqualTo(before);
        assertThat(orderService.findAll()).noneMatch(order -> order.orderNo().equals("SO-PLACE-NOUSER"));
    }

    @Test
    void unknownCompanyFailsBeforeAnyWrite() {
        int before = userService.require(1L).orderCount();

        assertThatThrownBy(() -> placementService.place(
                new CreateOrderCommand("SO-PLACE-NOCOMPANY", 1L, 999L,
                        List.of(new OrderItem("键盘", 1, BigDecimal.TEN)))))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("公司");

        assertThat(userService.require(1L).orderCount()).isEqualTo(before);
        assertThat(orderService.findAll()).noneMatch(order -> order.orderNo().equals("SO-PLACE-NOCOMPANY"));
    }
}
