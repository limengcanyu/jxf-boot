package org.asura.mybatisplus.druid.multi.datasource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

import org.asura.mybatisplus.druid.multi.datasource.domain.Order;
import org.asura.mybatisplus.druid.multi.datasource.domain.OrderItem;
import org.asura.mybatisplus.druid.multi.datasource.domain.OrderStatus;
import org.asura.mybatisplus.druid.multi.datasource.service.CrossDatabaseTxDemo;
import org.asura.mybatisplus.druid.multi.datasource.service.OrderService;
import org.asura.mybatisplus.druid.multi.datasource.service.UserService;
import org.asura.mybatisplus.druid.multi.datasource.service.dto.CreateOrderCommand;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 事务边界：单库事务能回滚，事务内切库不生效，乐观锁能拦住并发取消。
 */
@SpringBootTest
@TestPropertySource(properties = {
        "asura.datasource.user.url=jdbc:h2:mem:it_tx_user;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "asura.datasource.company.url=jdbc:h2:mem:it_tx_company;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "asura.datasource.order.url=jdbc:h2:mem:it_tx_order;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class OrderTransactionIT {

    @Autowired
    CrossDatabaseTxDemo crossDatabaseTxDemo;

    @Autowired
    UserService userService;

    @Autowired
    OrderService orderService;

    @Test
    void switchingDataSourceInsideTransactionStillHitsTheBoundConnection() {
        assertThatThrownBy(() -> crossDatabaseTxDemo.writeUserThenOrderAndFail("tx-demo"))
                .satisfies(e -> assertThat(e.getMessage().toLowerCase(Locale.ROOT))
                        // 第二条 SQL 打在用户库上，用户库没有 t_order
                        .contains("t_order"));
    }

    @Test
    void theWholeTransactionRolledBackSoNothingWasWritten() {
        assertThatThrownBy(() -> crossDatabaseTxDemo.writeUserThenOrderAndFail("tx-rollback"))
                .isInstanceOf(RuntimeException.class);

        assertThat(userService.findAll())
                .noneMatch(user -> user.username().equals("tx-rollback"));
    }

    @Test
    void cancelIsIdempotentAndBumpsVersion() {
        Order created = orderService.create(new CreateOrderCommand("SO-TX-CANCEL", 1L, 1L,
                List.of(new OrderItem("键盘", 1, new BigDecimal("99.00")))));

        Order cancelled = orderService.cancel(created.id());

        assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(cancelled.version()).isGreaterThan(created.version());

        Order again = orderService.cancel(created.id());
        assertThat(again.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(again.version()).isEqualTo(cancelled.version());
    }
}
