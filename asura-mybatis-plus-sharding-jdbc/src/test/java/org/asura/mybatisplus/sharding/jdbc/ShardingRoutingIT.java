package org.asura.mybatisplus.sharding.jdbc;

import org.asura.mybatisplus.sharding.jdbc.testsupport.AbstractShardingIT;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;

import org.asura.mybatisplus.sharding.jdbc.domain.Order;
import org.asura.mybatisplus.sharding.jdbc.domain.PageResult;
import org.asura.mybatisplus.sharding.jdbc.infrastructure.persistence.entity.OrderEntity;
import org.asura.mybatisplus.sharding.jdbc.infrastructure.persistence.mapper.OrderMapper;
import org.asura.mybatisplus.sharding.jdbc.service.OrderService;
import org.asura.mybatisplus.sharding.jdbc.service.ShardInspectionService;
import org.asura.mybatisplus.sharding.jdbc.service.dto.CreateOrderCommand;
import org.asura.mybatisplus.sharding.jdbc.service.dto.ShardTableStat;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 分片行为：插入落点、主键生成、有界 / 无界查询、分页归并、全表更新拦截。
 *
 * <p>断言用"前后差值"而不是绝对值，因为这些用例共享同一个 Spring 上下文和同一份内存库。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class ShardingRoutingIT extends AbstractShardingIT {

    @DynamicPropertySource
    static void shardingProperties(DynamicPropertyRegistry registry) {
        registerShardingDataSources(registry, "it_route");
    }

    @Autowired
    OrderService orderService;

    @Autowired
    ShardInspectionService inspection;

    @Autowired
    OrderMapper orderMapper;

    Map<String, Long> before;

    @BeforeEach
    void snapshot() {
        before = counts();
    }

    @Test
    void insertLandsOnDatabaseByUserIdAndTableByOrderId() {
        // userId 1 / 3 是奇数落到 ds_1，2 / 4 落到 ds_0；order_id 由雪花算法给，落到 t_order_0 或 _1
        for (long userId = 1; userId <= 4; userId++) {
            orderService.place(new CreateOrderCommand("IT-SHARD-" + userId, userId, new BigDecimal("1.00")));
        }

        assertThat(rowsOf("ds_0")).isEqualTo(2);
        assertThat(rowsOf("ds_1")).isEqualTo(2);
        // 四条记录一条不少地落在 2 库 × 2 表里：库级增量之和等于插入条数
        assertThat(rowsOf("ds_0") + rowsOf("ds_1")).isEqualTo(4);
    }

    @Test
    void snowflakeIdIsGeneratedByShardingLayerAndBackfilled() {
        Order order = orderService.place(new CreateOrderCommand(orderNo(), 11L, new BigDecimal("5.00")));

        // 19 位的雪花 ID：MP 不生成、由分片层的 keyGenerator 生成并通过 generated keys 回填
        assertThat(order.id()).isNotNull().isGreaterThan(1_000_000_000_000_000_000L);
    }

    @Test
    void queryWithShardingKeyReturnsOnlyThatUsersOrders() {
        orderService.place(new CreateOrderCommand(orderNo(), 101L, new BigDecimal("1.00")));
        orderService.place(new CreateOrderCommand(orderNo(), 101L, new BigDecimal("2.00")));
        orderService.place(new CreateOrderCommand(orderNo(), 102L, new BigDecimal("3.00")));

        List<Order> orders = orderService.listByUser(101L);

        assertThat(orders).hasSize(2).allMatch(order -> order.userId() == 101L);
    }

    @Test
    void queryWithoutShardingKeyBroadcastsAndStillFindsTheRow() {
        Order created = orderService.place(new CreateOrderCommand(orderNo(), 21L, new BigDecimal("6.00")));

        // order_no 不是分片键：这条查询会广播到 2 库 × 2 表
        assertThat(orderService.require(created.id()).orderNo()).isEqualTo(created.orderNo());
        assertThat(orderService.listByUser(21L)).hasSize(1);
    }

    @Test
    void paginationMergesTotalFromAllShards() {
        PageResult<Order> firstPage = orderService.page(1, 2);

        assertThat(firstPage.records()).hasSizeLessThanOrEqualTo(2);
        assertThat(firstPage.total()).isEqualTo(orderService.count());
        assertThat(firstPage.pages()).isEqualTo((firstPage.total() + 1) / 2);
    }

    @Test
    void countAggregatesEveryPhysicalTable() {
        long physicalRows = inspection.distribution().stream().mapToLong(ShardTableStat::rows).sum();

        assertThat(orderService.count()).isEqualTo(physicalRows);
    }

    @Test
    void updateByPrimaryKeyReachesTheOwningShard() {
        Order created = orderService.place(new CreateOrderCommand(orderNo(), 31L, new BigDecimal("8.00")));

        Order cancelled = orderService.cancel(created.id());

        assertThat(cancelled.status().name()).isEqualTo("CANCELLED");
        assertThat(orderService.require(created.id()).isCancelled()).isTrue();
    }

    @Test
    void fullTableUpdateIsBlockedBeforeItCanFanOutToEveryShard() {
        // 分片之后一条没有 where 的 update 会放大成 4 个物理表，MP 的攻击面拦截在这里正好有用
        assertThatThrownBy(() -> orderMapper.update(new OrderEntity(), Wrappers.emptyWrapper()))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Failed to process");
    }

    private Map<String, Long> counts() {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (ShardTableStat stat : inspection.distribution()) {
            counts.put(stat.dataSource() + "." + stat.table(), stat.rows());
        }
        return counts;
    }

    private long rowsOf(String dataSource) {
        return delta(dataSource, "t_order_0") + delta(dataSource, "t_order_1");
    }

    private long delta(String dataSource, String table) {
        return current(dataSource + "." + table) - before.getOrDefault(dataSource + "." + table, 0L);
    }

    private long current(String key) {
        return inspection.distribution().stream()
                .filter(stat -> (stat.dataSource() + "." + stat.table()).equals(key))
                .mapToLong(ShardTableStat::rows)
                .findFirst()
                .orElse(0L);
    }

    private static String orderNo() {
        return "IT-" + UUID.randomUUID();
    }
}
