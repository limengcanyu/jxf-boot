package org.asura.shardingsphere;

import java.math.BigDecimal;
import java.util.UUID;

import org.asura.shardingsphere.domain.Customer;
import org.asura.shardingsphere.domain.Order;
import org.asura.shardingsphere.service.CustomerService;
import org.asura.shardingsphere.service.OrderService;
import org.asura.shardingsphere.service.ShardInfoService;
import org.asura.shardingsphere.service.dto.CreateCustomerCommand;
import org.asura.shardingsphere.service.dto.CreateOrderCommand;
import org.asura.shardingsphere.testsupport.AbstractShardingSphereIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 读写分离规格（同库两池）：写走 ds_write、读走 ds_read，写完立刻读得到。
 *
 * <p>两个池指向同一个 MySQL 库，这是为了演示路由能力而不是复制延迟。
 * "读真的走了副本"用隔壁 {@link ReadWriteSplittingRoutingIT}（副本换成空库）来证明。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("readwrite-splitting")
class ReadWriteSplittingIT extends AbstractShardingSphereIT {

    @DynamicPropertySource
    static void shardingSphereProperties(DynamicPropertyRegistry registry) {
        registerDatabaseName(registry, "it_rw_same_db");
        registerDataSource(registry, "ds_write", "it_rw_same");
        registerDataSource(registry, "ds_read", "it_rw_same");
    }


    @Autowired
    OrderService orderService;

    @Autowired
    CustomerService customerService;

    @Autowired
    ShardInfoService shardInfoService;

    @Test
    void bothPoolsAreRegistered() {
        assertThat(shardInfoService.dataSources()).containsExactly("ds_write", "ds_read");
        assertThat(shardInfoService.ruleSet()).isEqualTo("readwrite-splitting");
    }

    @Test
    void orderWrittenThroughTheWritePoolIsReadable() {
        Order placed = orderService.place(new CreateOrderCommand("IT-RW-" + UUID.randomUUID(), 3L,
                new BigDecimal("8.80")));

        assertThat(orderService.require(placed.id()).orderNo()).isEqualTo(placed.orderNo());
        assertThat(orderService.page(1, 10).total()).isPositive();
    }

    @Test
    void singleTableAlsoFollowsTheReadWriteRoute() {
        // 11 位手机号：后 8 位用纳秒避免同一上下文里撞号
        String mobile = String.format("136%08d", Math.abs(System.nanoTime() % 100_000_000L));

        Customer customer = customerService.register(new CreateCustomerCommand("孙九", mobile));

        assertThat(customerService.findByMobile(mobile).id()).isEqualTo(customer.id());
    }
}
