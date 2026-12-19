package org.asura.hazelcast;

import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import com.hazelcast.config.Config;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 两个节点组成集群、共享同一份数据的端到端验证。
 *
 * <p>这是本模块唯一能证明"分布式真的成立"的测试。单机配置下成员数永远是 1，两个进程各写各的 map，
 * 接口都返回 200，实际什么都没共享 —— 这种"假分布式"只能靠两个实例互相读对方写的数据才能发现。
 *
 * <p>用编程式配置而不是 {@code my-hazelcast-cluster.yaml}：测试要固定端口段（68xx）、随机集群名，
 * 避免与本机真在跑的 5701/5702 撞车。
 */
class ClusterShareIT {

    private HazelcastInstance node1;
    private HazelcastInstance node2;

    @BeforeEach
    void setUp() {
        String cluster = "it-" + UUID.randomUUID();
        List<String> members = List.of("127.0.0.1:6801", "127.0.0.1:6802");
        node1 = start(cluster, "node-1", 6801, members);
        node2 = start(cluster, "node-2", 6802, members);

        // 集群组建是异步的：实例启动时 TCP-IP 发现还在重试，必须等成员数到位再断言
        awaitTrue(() -> node1.getCluster().getMembers().size() == 2, 30_000);
        awaitTrue(() -> node2.getCluster().getMembers().size() == 2, 30_000);
    }

    @AfterEach
    void tearDown() {
        if (node1 != null) {
            node1.shutdown();
        }
        if (node2 != null) {
            node2.shutdown();
        }
    }

    @Test
    @DisplayName("两个节点组成一个两成员集群")
    void twoNodesFormOneCluster() {
        assertThat(node1.getCluster().getMembers()).hasSize(2);
        assertThat(node2.getCluster().getMembers()).hasSize(2);
        assertThat(node1.getConfig().getClusterName()).isEqualTo(node2.getConfig().getClusterName());
    }

    @Test
    @DisplayName("节点 1 写入，节点 2 读到——这才是分布式")
    void dataWrittenOnOneNodeIsVisibleOnTheOther() {
        node1.<String, Long>getMap("shared").set("k", 42L);

        IMap<String, Long> mapOnNode2 = node2.getMap("shared");
        awaitTrue(() -> Long.valueOf(42L).equals(mapOnNode2.get("k")), 10_000);
        assertThat(mapOnNode2.get("k")).isEqualTo(42L);
    }

    @Test
    @DisplayName("merge 是原子的：两个节点各加 100 次，总数必须是 200")
    void mergeIsAtomic() throws Exception {
        IMap<String, Long> mapOnNode1 = node1.getMap("counter");
        IMap<String, Long> mapOnNode2 = node2.getMap("counter");
        mapOnNode1.set("hits", 0L);

        Thread t1 = new Thread(() -> {
            for (int i = 0; i < 100; i++) {
                mapOnNode1.merge("hits", 1L, Long::sum);
            }
        });
        Thread t2 = new Thread(() -> {
            for (int i = 0; i < 100; i++) {
                mapOnNode2.merge("hits", 1L, Long::sum);
            }
        });
        t1.start();
        t2.start();
        t1.join();
        t2.join();

        awaitTrue(() -> Long.valueOf(200L).equals(mapOnNode1.get("hits")), 10_000);
        assertThat(mapOnNode1.get("hits")).isEqualTo(200L);
    }

    private HazelcastInstance start(String cluster, String instanceName, int port, List<String> members) {
        Config config = new Config();
        config.setClusterName(cluster);
        config.setInstanceName(instanceName);
        config.setProperty("hazelcast.logging.type", "slf4j");
        config.getNetworkConfig().setPort(port).setPortAutoIncrement(false);
        config.getNetworkConfig().getJoin().getMulticastConfig().setEnabled(false);
        config.getNetworkConfig().getJoin().getTcpIpConfig().setEnabled(true).setMembers(members);
        config.getMapConfig("default").setBackupCount(1);
        return Hazelcast.newHazelcastInstance(config);
    }

    private static void awaitTrue(BooleanSupplier condition, long timeoutMillis) {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError("等待被中断", e);
            }
        }
        throw new AssertionError("等待超时（" + timeoutMillis + "ms）");
    }
}