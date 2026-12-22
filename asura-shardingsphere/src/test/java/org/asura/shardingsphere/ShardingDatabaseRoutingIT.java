package org.asura.shardingsphere;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import org.asura.shardingsphere.domain.Address;
import org.asura.shardingsphere.domain.Customer;
import org.asura.shardingsphere.service.AddressService;
import org.asura.shardingsphere.service.CustomerService;
import org.asura.shardingsphere.service.OrderService;
import org.asura.shardingsphere.service.ShardInfoService;
import org.asura.shardingsphere.service.dto.CreateAddressCommand;
import org.asura.shardingsphere.service.dto.CreateCustomerCommand;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 只分库规格：{@code t_order} 按 user_id 落到 ds_0 / ds_1，{@code t_address} 是广播表。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("sharding-databases")
class ShardingDatabaseRoutingIT extends AbstractShardingSphereIT {

    @DynamicPropertySource
    static void shardingSphereProperties(DynamicPropertyRegistry registry) {
        registerDatabaseName(registry, "it_dbs_db");
        registerDataSource(registry, "ds_0", "it_dbs_0");
        registerDataSource(registry, "ds_1", "it_dbs_1");
    }


    @Autowired
    OrderService orderService;

    @Autowired
    AddressService addressService;

    @Autowired
    CustomerService customerService;

    @Autowired
    ShardInfoService shardInfoService;

    Map<String, Long> before;

    @BeforeEach
    void snapshot() {
        before = ShardCounts.snapshot(shardInfoService);
    }

    @Test
    void ordersAreSpreadOverBothDatabases() {
        for (long userId = 1; userId <= 4; userId++) {
            orderService.place(new CreateOrderCommand(orderNo(), userId, new BigDecimal("1.00")));
        }

        Map<String, Long> after = ShardCounts.snapshot(shardInfoService);

        assertThat(ShardCounts.delta(before, after, "ds_0.t_order")).isPositive();
        assertThat(ShardCounts.delta(before, after, "ds_1.t_order")).isPositive();
        assertThat(ShardCounts.delta(before, after, "ds_0.t_order") + ShardCounts.delta(before, after, "ds_1.t_order"))
                .isEqualTo(4);
    }

    @Test
    void broadcastTableIsWrittenToEveryDatabase() {
        Address address = addressService.add(new CreateAddressCommand(9L, "杭州市西湖区"));

        Map<String, Long> after = ShardCounts.snapshot(shardInfoService);

        // 广播表写一份、每个物理库各落一条：这是广播表和普通单表的唯一区别
        assertThat(address.id()).isNotNull();
        assertThat(ShardCounts.delta(before, after, "ds_0.t_address")).isEqualTo(1);
        assertThat(ShardCounts.delta(before, after, "ds_1.t_address")).isEqualTo(1);
        assertThat(addressService.findAll()).anyMatch(found -> found.id().equals(address.id()));
    }

    @Test
    void unshardedTableFallsIntoTheSingleRule() {
        Customer customer = customerService.register(new CreateCustomerCommand("钱八", "13700006666"));

        assertThat(customer.id()).isNotNull();
        assertThat(customerService.findByMobile("13700006666").name()).isEqualTo("钱八");
    }

    private static String orderNo() {
        return "IT-DB-" + UUID.randomUUID();
    }

    /**
     * 分库规格下 user_id 是分库键：{@code -1} 会让 ShardingSphere 拼出 {@code ds_-1} 并抛
     * {@code No sharding database route info}（改前对外是 500）。现在在服务层就挡住，如实传进真库也走不到路由。
     */
    @Test
    void negativeShardKeyIsRejectedBeforeRouting() {
        assertThatThrownBy(() -> orderService.listByUser(-1L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("分库键");
    }
}
