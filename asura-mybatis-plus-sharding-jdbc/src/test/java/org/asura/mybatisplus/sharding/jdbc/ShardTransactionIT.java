package org.asura.mybatisplus.sharding.jdbc;

import org.asura.mybatisplus.sharding.jdbc.testsupport.AbstractShardingIT;
import java.util.Map;

import org.asura.mybatisplus.sharding.jdbc.service.ShardInspectionService;
import org.asura.mybatisplus.sharding.jdbc.service.ShardTransactionService;
import org.asura.mybatisplus.sharding.jdbc.service.dto.ShardTableStat;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 跨库事务：LOCAL 事务能兜住异常回滚，兜不住提交阶段的部分成功。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class ShardTransactionIT extends AbstractShardingIT {

    @DynamicPropertySource
    static void shardingProperties(DynamicPropertyRegistry registry) {
        registerShardingDataSources(registry, "it_tx");
    }

    @Autowired
    ShardTransactionService transactionService;

    @Autowired
    ShardInspectionService inspection;

    @Test
    void exceptionInsideLocalTransactionRollsBackEveryPhysicalDatabase() {
        Map<String, Long> before = snapshot();

        assertThatThrownBy(() -> transactionService.placeAcrossDatabasesThenFail(
                "IT-TX-A", 41L, "IT-TX-B", 42L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("模拟业务失败");

        // 41 → ds_1，42 → ds_0；两个库都不应该留下数据
        assertThat(snapshot()).isEqualTo(before);
    }

    private Map<String, Long> snapshot() {
        return inspection.distribution().stream()
                .collect(java.util.stream.Collectors.toMap(
                        stat -> stat.dataSource() + "." + stat.table(),
                        ShardTableStat::rows));
    }
}
