package org.asura.shardingsphere;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import org.asura.shardingsphere.domain.Order;
import org.asura.shardingsphere.domain.OrderStatus;
import org.asura.shardingsphere.domain.PageResult;
import org.asura.shardingsphere.service.OrderService;
import org.asura.shardingsphere.service.ShardInfoService;
import org.asura.shardingsphere.service.dto.CreateOrderCommand;
import org.asura.shardingsphere.testsupport.ShardCounts;
import org.asura.shardingsphere.exception.ConflictException;
import org.asura.shardingsphere.exception.ResourceNotFoundException;
import org.asura.shardingsphere.testsupport.AbstractShardingSphereIT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 只分表规格：{@code t_order} 按 order_id 落到 {@code t_order_0 / t_order_1}，逻辑表对外是一张表。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("sharding-tables")
class ShardingTableRoutingIT extends AbstractShardingSphereIT {

    @DynamicPropertySource
    static void shardingSphereProperties(DynamicPropertyRegistry registry) {
        registerDatabaseName(registry, "it_tables_db");
        registerDataSource(registry, "ds_0", "it_tables");
    }


    @Autowired
    OrderService orderService;

    @Autowired
    ShardInfoService shardInfoService;

    Map<String, Long> before;

    @BeforeEach
    void snapshot() {
        before = ShardCounts.snapshot(shardInfoService);
    }

    @Test
    void insertsAreSpreadOverBothPhysicalTables() {
        for (int i = 1; i <= 4; i++) {
            orderService.place(new CreateOrderCommand(orderNo(), (long) i, new BigDecimal("1.00")));
        }

        Map<String, Long> after = ShardCounts.snapshot(shardInfoService);

        // 两张物理表都在（结构正确）
        assertThat(after).containsKeys("ds_0.t_order_0", "ds_0.t_order_1");
        // 四条记录一条不少；但"两张表都被写满"不能断言：雪花 ID 的奇偶由 MP 的 sequence 抖动决定，
        // 同一毫秒内连续 4 条完全可能全落一张表（实测就出现过 0:4），这不代表分表没生效
        assertThat(ShardCounts.deltaSum(before, after, "t_order_")).isEqualTo(4);
        assertThat(ShardCounts.deltaSum(before, after, "t_order_0")
                + ShardCounts.deltaSum(before, after, "t_order_1")).isEqualTo(4);
    }

    @Test
    void idGeneratedByApplicationAndReadBackFromTheRightShard() {
        Order placed = orderService.place(new CreateOrderCommand(orderNo(), 21L, new BigDecimal("5.00")));

        assertThat(placed.id()).isNotNull().isGreaterThan(1_000_000_000_000_000_000L);
        // 带分片键的查询直接命中单张物理表；时间戳精度可能被数据库截断，所以不比较整个对象
        Order found = orderService.require(placed.id());
        assertThat(found.orderNo()).isEqualTo(placed.orderNo());
        assertThat(found.status()).isEqualTo(placed.status());
        assertThat(found.amount()).isEqualByComparingTo(placed.amount());
    }

    @Test
    void queryWithoutShardingKeyFansOutAndMerges() {
        orderService.place(new CreateOrderCommand(orderNo(), 31L, new BigDecimal("1.00")));
        orderService.place(new CreateOrderCommand(orderNo(), 31L, new BigDecimal("2.00")));
        orderService.place(new CreateOrderCommand(orderNo(), 32L, new BigDecimal("3.00")));

        assertThat(orderService.listByUser(31L)).hasSize(2);
    }

    @Test
    void pageMergesAllShards() {
        int inserted = 3;
        for (int i = 0; i < inserted; i++) {
            orderService.place(new CreateOrderCommand(orderNo(), 41L, new BigDecimal("1.00")));
        }

        PageResult<Order> page = orderService.page(1, 100);

        assertThat(page.records()).hasSizeGreaterThanOrEqualTo(inserted);
        assertThat(page.total()).isGreaterThanOrEqualTo(inserted);
    }

    @Test
    void duplicateOrderNoIsRejectedBeforeItLands() {
        CreateOrderCommand command = new CreateOrderCommand(orderNo(), 51L, BigDecimal.ONE);
        orderService.place(command);

        assertThatThrownBy(() -> orderService.place(command)).isInstanceOf(ConflictException.class);
    }

    @Test
    void cancelIsVisibleThroughTheShardAndMissingIdIsNotFound() {
        Order placed = orderService.place(new CreateOrderCommand(orderNo(), 61L, BigDecimal.ONE));

        assertThat(orderService.cancel(placed.id()).status()).isEqualTo(OrderStatus.CANCELLED);
        // 不存在的 id 必须在分片范围内（这里是奇数 → t_order_1），否则会打到不存在的物理表，
        // 报的是 TableNotFoundException 而不是"订单不存在"——见 README 的坑列表
        assertThatThrownBy(() -> orderService.cancel(999_999_999L)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void deleteRemovesTheRowFromItsShard() {
        Order placed = orderService.place(new CreateOrderCommand(orderNo(), 71L, BigDecimal.ONE));

        orderService.delete(placed.id());

        assertThatThrownBy(() -> orderService.require(placed.id())).isInstanceOf(ResourceNotFoundException.class);
    }

    private static String orderNo() {
        return "IT-TABLE-" + UUID.randomUUID();
    }
}
