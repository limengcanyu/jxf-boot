package org.asura.hazelcast.service;

import java.util.Map;
import java.util.UUID;

import com.hazelcast.config.Config;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 计数器逻辑，用一个进程内的独立 Hazelcast 实例验证，不起 Spring。
 *
 * <p>实例用编程式配置并随机集群名 + 独立端口段（67xx），避免和本机真在跑的 5701 撞上 ——
 * 直接 {@code Hazelcast.newHazelcastInstance()} 会去抢默认端口，开发机上很容易失败。
 */
class CounterServiceTest {

    private HazelcastInstance instance;
    private CounterService counterService;

    @BeforeEach
    void setUp() {
        Config config = new Config();
        config.setClusterName("test-" + UUID.randomUUID());
        config.setProperty("hazelcast.logging.type", "slf4j");
        config.getNetworkConfig().setPort(6701).setPortAutoIncrement(true).setPortCount(20);
        config.getNetworkConfig().getJoin().getMulticastConfig().setEnabled(false);
        config.getNetworkConfig().getJoin().getTcpIpConfig().setEnabled(false);
        instance = Hazelcast.newHazelcastInstance(config);
        counterService = new CounterService(instance);
    }

    @AfterEach
    void tearDown() {
        if (instance != null) {
            instance.shutdown();
        }
    }

    @Test
    @DisplayName("不存在的计数器读作 0，不是 null")
    void missingCounterReadsZero() {
        assertThat(counterService.get("never-used")).isZero();
    }

    @Test
    @DisplayName("自增返回新值，从 1 开始")
    void incrementReturnsNewValue() {
        assertThat(counterService.increment("hits")).isEqualTo(1L);
        assertThat(counterService.increment("hits")).isEqualTo(2L);
        assertThat(counterService.get("hits")).isEqualTo(2L);
    }

    @Test
    @DisplayName("清零返回 0，之后再读仍是 0 而不是 null")
    void resetKeepsKeyAlive() {
        counterService.increment("hits");
        assertThat(counterService.reset("hits")).isZero();
        assertThat(counterService.get("hits")).isZero();
        assertThat(instance.getMap(CounterService.MAP_NAME).containsKey("hits")).isTrue();
    }

    @Test
    @DisplayName("清零一个从未存在的计数器不会把它创建出来——DELETE 必须幂等")
    void resetDoesNotCreateMissingCounter() {
        // 改回 set(name, 0L) 的话，这里 containsKey 会变成 true，
        // 快照里从此多一条 ghost:0，两个节点都能看到
        assertThat(counterService.reset("ghost")).isZero();
        assertThat(instance.getMap(CounterService.MAP_NAME).containsKey("ghost")).isFalse();
        assertThat(counterService.snapshot()).doesNotContainKey("ghost");
        assertThat(counterService.get("ghost")).isZero();
    }

    @Test
    @DisplayName("快照包含所有计数器")
    void snapshotContainsAllCounters() {
        counterService.increment("a");
        counterService.increment("a");
        counterService.increment("b");

        Map<String, Long> snapshot = counterService.snapshot();
        assertThat(snapshot).containsEntry("a", 2L).containsEntry("b", 1L);
    }

    @Test
    @DisplayName("集群视图：单机实例 size 是 1，member id 非空")
    void clusterViewOfSingleInstance() {
        assertThat(counterService.memberCount()).isEqualTo(1);
        assertThat(counterService.localMemberId()).hasSize(8);
        assertThat(counterService.clusterName()).startsWith("test-");
        assertThat(counterService.memberAddresses()).hasSize(1);
        assertThat(counterService.memberAddresses().get(0)).contains(":");
    }
}