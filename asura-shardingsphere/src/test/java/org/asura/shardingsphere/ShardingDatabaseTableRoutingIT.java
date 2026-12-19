package org.asura.shardingsphere;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import org.asura.shardingsphere.service.OrderService;
import org.asura.shardingsphere.service.ShardInfoService;
import org.asura.shardingsphere.service.dto.CreateOrderCommand;
import org.asura.shardingsphere.testsupport.AbstractShardingSphereIT;
import org.asura.shardingsphere.testsupport.ShardCounts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 分库又分表：库按 user_id、表按 order_id，4 条记录应铺开到 2 库 × 2 表。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("sharding-databases-tables")
class ShardingDatabaseTableRoutingIT extends AbstractShardingSphereIT {

    @DynamicPropertySource
    static void shardingSphereProperties(DynamicPropertyRegistry registry) {
        registerDatabaseName(registry, "it_dbt_db");
        registerDataSource(registry, "ds_0", "it_dbt_0");
        registerDataSource(registry, "ds_1", "it_dbt_1");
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
    void ordersLandOnBothDatabasesAndBothTables() {
        for (long userId = 1; userId <= 8; userId++) {
            orderService.place(new CreateOrderCommand(orderNo(), userId, new BigDecimal("1.00")));
        }

        Map<String, Long> after = ShardCounts.snapshot(shardInfoService);

        assertThat(ShardCounts.deltaSum(before, after, "ds_0.t_order_")).isPositive();
        assertThat(ShardCounts.deltaSum(before, after, "ds_1.t_order_")).isPositive();
        assertThat(ShardCounts.deltaSum(before, after, "t_order_")).isEqualTo(8);
        assertThat(shardInfoService.distribution())
                .flatExtracting(stat -> java.util.List.of(stat.dataSource() + "." + stat.table()))
                .contains("ds_0.t_order_0", "ds_0.t_order_1", "ds_1.t_order_0", "ds_1.t_order_1");
    }

    @Test
    void pageSpansBothLevelsOfSharding() {
        for (long userId = 101; userId <= 104; userId++) {
            orderService.place(new CreateOrderCommand(orderNo(), userId, new BigDecimal("2.00")));
        }

        assertThat(orderService.page(1, 100).records()).hasSizeGreaterThanOrEqualTo(4);
        assertThat(orderService.page(1, 100).total()).isEqualTo(orderService.count());
    }

    private static String orderNo() {
        return "IT-DBT-" + UUID.randomUUID();
    }
}
