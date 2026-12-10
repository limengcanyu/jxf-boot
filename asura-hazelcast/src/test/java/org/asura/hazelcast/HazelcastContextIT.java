package org.asura.hazelcast;

import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Hazelcast 装配是否真的成立。
 *
 * <p>这是 {@code *IT} 而不是 {@code *Test}：它必须启 Spring 才有意义（要验证的是"自动配置把
 * HazelcastInstance 变成了 bean"），按 {@code TESTING.md} 这类测试走 failsafe。</p>
 *
 * <p>为什么必须显式 {@code classes}：模块里故意有 3 个 {@code @SpringBootApplication}
 * （主类 + A1/A2 模拟两个节点），不指定就报 "Found multiple @SpringBootConfiguration annotated classes"。</p>
 */
@SpringBootTest(classes = AsuraHazelcastApplication.class)
class HazelcastContextIT {

    @Autowired
    HazelcastInstance hazelcastInstance;

    @Autowired
    MathService mathService;

    @Test
    void instanceIsWiredAndNamedFromConfigFile() {
        assertThat(hazelcastInstance).isNotNull();
        // 集群名来自 config/my-hazelcast.yaml，改配置能被读到说明自动配置确实加载了那个文件
        assertThat(hazelcastInstance.getConfig().getClusterName()).isEqualTo("dev");
        assertThat(hazelcastInstance.getCluster().getMembers()).isNotEmpty();
    }

    @Test
    void distributedMapIsSharedThroughTheInstance() {
        IMap<Integer, Integer> map = hazelcastInstance.getMap("piDecimals");
        map.clear();

        mathService.computePiDecimal(41);

        // MathService 把计算结果写进 IMap；能读回来说明"计算 → 分布式缓存"这条链路是通的
        assertThat(map.get(1)).isEqualTo(42);
    }
}
