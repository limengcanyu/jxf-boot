package org.asura.modulith.structure.order;

import org.asura.modulith.structure.testsupport.ModulithTestApi;
import org.asura.test.Wait;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 失败分支：库存不够时订单要被明确拒绝，而不是一直挂在 PENDING。
 * <p>
 * 这是事件驱动最容易出错的地方——"库存不足"若用异常表达，
 * 监听器就会把它当成故障反复重投，订单永远停在 PENDING。这里用业务结果表达，
 * 监听器照常把结果事件发出去，订单得以收口。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:modulith-order-rejected;MODE=MySQL;DB_CLOSE_DELAY=-1")
class OrderRejectedIT {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbc;

    private ModulithTestApi api;

    @BeforeEach
    void setUp() {
        api = new ModulithTestApi(port);
    }

    @Test
    void shortageRejectsOrderWithReasonAndKeepsStock() {
        ModulithTestApi.Result placed = api.post("/api/orders",
                """
                {"userId": 1, "productId": 2, "quantity": 1}
                """);
        assertThat(placed.status()).isEqualTo(202);
        long orderId = placed.body().get("orderId").asLong();

        Wait.until(() -> "REJECTED".equals(status(orderId)), TIMEOUT,
                "商品 2 库存为 0，订单 " + orderId + " 应被拒绝");

        assertThat(rejectReason(orderId))
                .as("拒绝必须给出可读原因，否则只能靠翻日志猜")
                .contains("库存不足")
                .contains("可用 0");
        assertThat(stock(2)).isZero();
    }

    @Test
    void stockIsNotOverSoldWhenQuantityExceedsAvailable() {
        int stockBefore = stock(1);

        ModulithTestApi.Result placed = api.post("/api/orders",
                """
                {"userId": 1, "productId": 1, "quantity": %d}
                """.formatted(stockBefore + 1));
        long orderId = placed.body().get("orderId").asLong();

        Wait.until(() -> "REJECTED".equals(status(orderId)), TIMEOUT, "超量下单应被拒绝");

        assertThat(stock(1))
                .as("扣减靠一条 stock >= quantity 的 UPDATE，不足时不能扣成负数")
                .isEqualTo(stockBefore);
    }

    private String status(long orderId) {
        return jdbc.sql("SELECT status FROM orders WHERE id = :id")
                .param("id", orderId)
                .query(String.class)
                .optional()
                .orElse("MISSING");
    }

    private String rejectReason(long orderId) {
        return jdbc.sql("SELECT reject_reason FROM orders WHERE id = :id")
                .param("id", orderId)
                .query(String.class)
                .optional()
                .orElse("");
    }

    private int stock(long productId) {
        return jdbc.sql("SELECT stock FROM product WHERE id = :id")
                .param("id", productId)
                .query(Integer.class)
                .single();
    }
}
