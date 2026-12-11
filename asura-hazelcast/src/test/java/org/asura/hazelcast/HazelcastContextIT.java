package org.asura.hazelcast;

import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import org.asura.hazelcast.service.CounterService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Hazelcast 装配是否真的成立。
 *
 * <p>这是 {@code *IT} 而不是 {@code *Test}：它必须启 Spring 才有意义（要验证的是"自动配置把
 * HazelcastInstance 变成了 bean、并读了指定配置文件"），按 {@code TESTING.md} 这类测试走 failsafe。</p>
 *
 * <p>必须显式 {@code classes}：模块里故意有 3 个 {@code @SpringBootApplication}
 * （主类 + A1/A2 模拟两个节点），不指定就报 "Found multiple @SpringBootConfiguration annotated classes"。</p>
 */
@SpringBootTest(classes = AsuraHazelcastApplication.class)
class HazelcastContextIT {

    @Autowired
    private HazelcastInstance hazelcastInstance;

    @Autowired
    private CounterService counterService;

    @Test
    @DisplayName("配置文件被真正加载：集群名来自 my-hazelcast.yaml")
    void instanceIsWiredAndNamedFromConfigFile() {
        assertThat(hazelcastInstance).isNotNull();
        assertThat(hazelcastInstance.getConfig().getClusterName()).isEqualTo("asura-single");
        assertThat(hazelcastInstance.getCluster().getMembers()).isNotEmpty();
    }

    @Test
    @DisplayName("计数 → 分布式 map 这条链路是通的")
    void counterIsBackedByDistributedMap() {
        IMap<String, Long> map = hazelcastInstance.getMap(CounterService.MAP_NAME);
        map.clear();

        assertThat(counterService.increment("it")).isEqualTo(1L);

        // 能从 IMap 直接读到，说明 service 确实写进了 Hazelcast 而不是本地变量
        assertThat(map.get("it")).isEqualTo(1L);
    }

    @Test
    @DisplayName("单机配置下成员数为 1，说明没连上任何别的节点")
    void singleNodeCluster() {
        assertThat(counterService.memberCount()).isEqualTo(1);
    }
}