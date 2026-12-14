package org.asura.modulith.structure.order;

import org.asura.modulith.structure.testsupport.ModulithTestApi;
import org.asura.test.container.AbstractMySQLIntegrationTest;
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
 * 下单主链路：同步校验用户 + 异步扣库存 + 事件回写状态。
 * <p>
 * 断言落在业务结果上：HTTP 先回 202（不是 201），随后状态被事件改成 CONFIRMED，
 * 库存真的少了，事件注册表里的记录被清空。这几条同时成立才算链路通。
 * <p>
 * 用 {@code Wait.until} 轮询数据库，不用 {@code Thread.sleep}——事件是异步线程处理的，
 * 睡固定时间要么慢要么偶发红。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OrderFlowIT extends AbstractMySQLIntegrationTest {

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
    void orderIsAcceptedThenConfirmedAndStockDecreases() {
        int stockBefore = stock(1);

        ModulithTestApi.Result placed = api.post("/api/orders",
                """
                {"userId": 1, "productId": 1, "quantity": 2}
                """);

        assertThat(placed.status())
                .as("下单只是受理，库存结果稍后才回来，必须是 202 而不是 201")
                .isEqualTo(202);
        assertThat(placed.body().get("status").asString()).isEqualTo("PENDING");
        long orderId = placed.body().get("orderId").asLong();

        Wait.until(() -> "CONFIRMED".equals(status(orderId)), TIMEOUT,
                "订单 " + orderId + " 应被库存事件确认为 CONFIRMED");

        assertThat(stock(1)).isEqualTo(stockBefore - 2);
        assertThat(api.get("/api/orders/" + orderId).body().get("status").asString()).isEqualTo("CONFIRMED");
        Wait.until(() -> unsettledEvents() == 0, TIMEOUT, "所有事件都应投递成功并从注册表删除");
    }

    @Test
    void unknownUserIsRejectedSynchronouslyWithoutCreatingOrder() {
        long ordersBefore = count("orders");

        ModulithTestApi.Result result = api.post("/api/orders",
                """
                {"userId": 9999, "productId": 1, "quantity": 1}
                """);

        assertThat(result.status()).isEqualTo(404);
        assertThat(result.body().get("title").asString()).isEqualTo("用户不存在");
        assertThat(count("orders"))
                .as("校验失败不能留下订单：那要靠事件回滚来收拾，等于把问题推给下游")
                .isEqualTo(ordersBefore);
    }

    @Test
    void invalidQuantityIsRejectedBeforeAnyWork() {
        ModulithTestApi.Result result = api.post("/api/orders",
                """
                {"userId": 1, "productId": 1, "quantity": 0}
                """);

        assertThat(result.status()).isEqualTo(400);
        assertThat(result.body().get("title").asString()).isEqualTo("参数校验失败");
    }

    @Test
    void missingProductKeepsOrderPendingAndEventFailedForRetry() {
        int stockBefore = stock(1);

        ModulithTestApi.Result placed = api.post("/api/orders",
                """
                {"userId": 1, "productId": 404, "quantity": 1}
                """);
        assertThat(placed.status()).isEqualTo(202);
        long orderId = placed.body().get("orderId").asLong();

        Wait.until(() -> failedEvents() >= 1, TIMEOUT, "商品不存在时事件应停在注册表里等重投");

        assertThat(status(orderId))
                .as("事件没处理成功，订单就不能被判定为已确认")
                .isEqualTo("PENDING");
        assertThat(stock(1)).isEqualTo(stockBefore);
    }

    private String status(long orderId) {
        return jdbc.sql("SELECT status FROM orders WHERE id = :id")
                .param("id", orderId)
                .query(String.class)
                .optional()
                .orElse("MISSING");
    }

    private int stock(long productId) {
        return jdbc.sql("SELECT stock FROM product WHERE id = :id")
                .param("id", productId)
                .query(Integer.class)
                .single();
    }

    private long count(String table) {
        return jdbc.sql("SELECT COUNT(*) FROM " + table).query(Long.class).single();
    }

    /**
     * 表名必须大写：MySQL 在 Linux 上按表名大小写敏感，Modulith 的建表脚本就是大写。
     */
    private long unsettledEvents() {
        return jdbc.sql("SELECT COUNT(*) FROM EVENT_PUBLICATION").query(Long.class).single();
    }

    private long failedEvents() {
        return jdbc.sql("SELECT COUNT(*) FROM EVENT_PUBLICATION WHERE STATUS = 'FAILED'").query(Long.class).single();
    }
}
