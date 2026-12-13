package org.asura.shardingsphere;

import java.math.BigDecimal;
import java.util.UUID;

import org.asura.shardingsphere.domain.Order;
import org.asura.shardingsphere.service.OrderService;
import org.asura.shardingsphere.service.dto.CreateOrderCommand;
import org.asura.shardingsphere.exception.ResourceNotFoundException;
import org.asura.shardingsphere.testsupport.AbstractShardingSphereIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 证明"读真的被路由到副本":把 ds_read 换成另一个空库。
 *
 * <p>如果读还在走 ds_write，这里应该能查到；查不到才说明读落到了 ds_read。
 * 这条用例比"读到了数据"的断言更能说明路由生效——它排除掉了"读写都打主库"的假象。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("readwrite-splitting")
class ReadWriteSplittingRoutingIT extends AbstractShardingSphereIT {

    @DynamicPropertySource
    static void shardingSphereProperties(DynamicPropertyRegistry registry) {
        registerDatabaseName(registry, "it_rw_shadow_db");
        registerDataSource(registry, "ds_write", "it_rw_primary");
        registerDataSource(registry, "ds_read", "it_rw_shadow");
    }


    @Autowired
    OrderService orderService;

    @Test
    void writeLandsOnPrimaryWhileReadGoesToEmptyReplica() {
        Order placed = orderService.place(new CreateOrderCommand("IT-RW-SHADOW-" + UUID.randomUUID(), 5L,
                new BigDecimal("1.00")));

        assertThat(placed.id()).isNotNull();
        assertThatThrownBy(() -> orderService.require(placed.id()))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}
