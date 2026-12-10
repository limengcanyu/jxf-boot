package org.asura.test.container;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.consul.ConsulContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * Consul 容器测试基类。
 *
 * <p>用法：测试类继承本类并加 {@code @SpringBootTest}，
 * 容器地址会自动注入 {@code spring.cloud.consul.host/port}。</p>
 *
 * <p>Consul 必须用 {@code agent -dev} 启动，否则容器里没有 agent，8500 端口不接受 HTTP 请求。
 * 容器同样是 JVM 级单例，故意不加 {@code @Container}（原因见 {@link AbstractRedisIntegrationTest}）。</p>
 */
@Testcontainers(disabledWithoutDocker = true)
public abstract class AbstractConsulIntegrationTest {

    public static final int CONSUL_PORT = 8500;

    private static final Logger log = LoggerFactory.getLogger(AbstractConsulIntegrationTest.class);

    private static final ConsulContainer CONSUL = startContainer();

    static {
        if (CONSUL != null) {
            // 必须用系统属性，不能用 @DynamicPropertySource：
            // spring.config.import 在 EnvironmentPostProcessor 阶段解析，而 @DynamicPropertySource
            // 是通过 ApplicationContextInitializer 注入的，时机更晚，ConsulConfigDataLocationResolver
            // 看不到它——表现是 "config data resource ... cannot be found"，看起来像 KV 里没数据。
            // 系统属性优先级高于 application.yml，是这个阶段唯一可靠的入口。
            System.setProperty("spring.cloud.consul.host", CONSUL.getHost());
            System.setProperty("spring.cloud.consul.port", String.valueOf(CONSUL.getMappedPort(CONSUL_PORT)));
        }
    }

    private static ConsulContainer startContainer() {
        try {
            // 不要再调 withConsulCommand("agent -dev ...")：ConsulContainer 默认已经带
            // agent -dev -client 0.0.0.0，重复追加会在容器里起第二个 agent，
            // 报 "Failed to start RPC layer: listen tcp 127.0.0.1:8300: bind: address already in use".
            ConsulContainer container = new ConsulContainer(DockerImageName.parse("hashicorp/consul:1.20"));
            container.start();
            return container;
        } catch (RuntimeException e) {
            log.error("Consul 容器启动失败，测试将连接本地 {}", CONSUL_PORT, e);
            return null;
        }
    }

    protected static boolean isDockerAvailable() {
        return CONSUL != null;
    }

    /**
     * @return 宿主机上的 Consul HTTP 地址，形如 {@code http://localhost:32768}，供测试直接读写 KV
     */
    protected static String consulHttpUrl() {
        return "http://" + CONSUL.getHost() + ":" + CONSUL.getMappedPort(CONSUL_PORT);
    }

    @DynamicPropertySource
    static void consulProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.cloud.consul.host", () -> CONSUL == null ? "127.0.0.1" : CONSUL.getHost());
        registry.add("spring.cloud.consul.port",
                () -> CONSUL == null ? String.valueOf(CONSUL_PORT) : String.valueOf(CONSUL.getMappedPort(CONSUL_PORT)));
    }
}