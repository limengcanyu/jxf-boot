package org.asura.consul;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockStatic;

/**
 * 启动类与 {@code application.yml} 里的契约。
 *
 * <p>这里不起 Spring 上下文：{@code spring.config.import: consul:} 在环境准备阶段就要连 Consul，
 * 没有容器时直接启动失败。所以 Consul 的真实性交给 {@code AsuraConsulIT}，
 * 这里只钉那些"改了就静默失效"的配置。
 */
class AsuraConsulApplicationTest {

    @Test
    @DisplayName("带 @SpringBootApplication，且能直接实例化")
    void declaresAnnotation() {
        assertThat(AsuraConsulApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
        assertThat(new AsuraConsulApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 只做一件事：委托给 SpringApplication.run")
    void mainDelegatesToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraConsulApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraConsulApplication.class), same(args)));
        }
    }

    @Test
    @DisplayName("spring.config.import 只能是 consul:，写死地址会让 host/port 全部失效")
    void configImportMustNotHardcodeAddress() {
        // 注意路径：import 在 spring.config 下，不在 spring.cloud.consul 下
        Object value = asMap(asMap(config().get("spring")).get("config")).get("import");

        assertThat(value).isEqualTo("consul:");
        // 写成 consul:localhost:8500 时，spring.cloud.consul.host/port 对配置读取和健康检查都不再生效
        assertThat(value.toString()).doesNotContain("localhost").doesNotContain("8500");
    }

    @Test
    @DisplayName("KV 路径由 prefixes + default-context + data-key 拼出 config/asura-consul/data")
    void kvPathMatchesIntegrationTest() {
        Map<String, Object> consulConfig = asMap(consulSection(config()).get("config"));

        assertThat(consulConfig.get("prefixes")).isEqualTo(List.of("config"));
        assertThat(consulConfig.get("default-context")).isEqualTo("${spring.application.name}");
        assertThat(consulConfig.get("data-key")).isEqualTo("data");
        assertThat(consulConfig.get("format")).isEqualTo("YAML");
        assertThat(asMap(consulConfig.get("watch")).get("enabled")).isEqualTo(true);
    }

    @Test
    @DisplayName("instance-id 必须带随机后缀，否则多实例会互相覆盖")
    void instanceIdIsUniquePerInstance() {
        Map<String, Object> discovery = asMap(consulSection(config()).get("discovery"));

        assertThat(discovery.get("instance-id").toString()).contains("${random.uuid}");
        // service-name 必须是一个名字：写成 asura-consul-instance1/2 就是两个"服务"，服务发现不成立
        assertThat(discovery.get("service-name")).isEqualTo("${spring.application.name}");
    }

    @Test
    @DisplayName("健康检查打 readiness，不能打 /actuator/health——后者聚合了 consul 自己，会形成自我引用")
    void healthCheckUsesReadinessNotAggregateHealth() {
        Map<String, Object> discovery = asMap(consulSection(config()).get("discovery"));

        assertThat(discovery.get("health-check-path")).isEqualTo("/actuator/health/readiness");
        // 依赖它的探针分组必须打开，否则这个路径直接 404，实例永远是 critical
        Map<String, Object> health = asMap(asMap(asMap(config().get("management")).get("endpoint")).get("health"));
        assertThat(asMap(health.get("probes")).get("enabled")).isEqualTo(true);
    }

    @Test
    @DisplayName("必须设 critical 超时：kill -9 的实例没人注销，会永久留在 catalog 里")
    void deadInstanceIsEventuallyRemoved() {
        Map<String, Object> discovery = asMap(consulSection(config()).get("discovery"));

        assertThat(discovery.get("health-check-critical-timeout"))
                .as("没有它，instance-id 每次重启都变，旧条目永远不会被清掉")
                .isEqualTo("1m");
        assertThat(discovery.get("health-check-interval")).isEqualTo("10s");
    }

    @Test
    @DisplayName("暴露 refresh 端点，否则改了 KV 只能等 watch 触发，没法手动刷")
    void refreshEndpointIsExposed() {
        Map<String, Object> management = asMap(config().get("management"));
        Object expose = asMap(asMap(management.get("endpoints")).get("web")).get("exposure");

        assertThat(asMap(expose).get("include").toString()).contains("refresh").contains("health");
    }

    private Map<String, Object> config() {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("application.yml")) {
            assertThat(in).as("application.yml 必须在 classpath 根下").isNotNull();
            return new Yaml().load(in);
        } catch (Exception e) {
            throw new IllegalStateException("读取 application.yml 失败", e);
        }
    }

    private Map<String, Object> consulSection(Map<String, Object> root) {
        return asMap(asMap(asMap(root.get("spring")).get("cloud")).get("consul"));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object value) {
        assertThat(value).as("配置节点必须是 map").isInstanceOf(Map.class);
        return (Map<String, Object>) value;
    }

}