package org.asura.test.container;

import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * Elasticsearch 容器测试基类。
 *
 * <p>用官方镜像 + {@code discovery.type=single-node} + 关掉 security：单节点够测查询/聚合，
 * 关掉 TLS 省掉证书配置。生产环境务必开 security，别照抄这里的启动参数。</p>
 *
 * <p>没有用 {@code testcontainers-elasticsearch} 模块：它本质就是这个 {@link GenericContainer} 的薄封装，
 * 多一个依赖不值当。容器是 JVM 级单例，Docker 不可用时跳过（原因见 {@link AbstractRedisIntegrationTest}）。</p>
 */
@Testcontainers(disabledWithoutDocker = true)
public abstract class AbstractElasticsearchIntegrationTest {

    private static final Logger log = LoggerFactory.getLogger(AbstractElasticsearchIntegrationTest.class);

    /** 客户端是 9.x，镜像也用 9.x；大版本不一致时客户端可能拒绝连接。 */
    private static final String IMAGE = "docker.elastic.co/elasticsearch/elasticsearch:9.2.0";

    private static final GenericContainer<?> ELASTIC = startContainer();

    private static GenericContainer<?> startContainer() {
        try {
            GenericContainer<?> container = new GenericContainer<>(DockerImageName.parse(IMAGE))
                    .withEnv("discovery.type", "single-node")
                    .withEnv("xpack.security.enabled", "false")
                    .withEnv("ES_JAVA_OPTS", "-Xms512m -Xmx512m")
                    .withExposedPorts(9200)
                    // 首次启动要写系统索引，给足时间，否则 CI 上偶发超时
                    .withStartupTimeout(Duration.ofMinutes(3));
            container.start();
            return container;
        } catch (RuntimeException e) {
            log.error("Elasticsearch 容器启动失败，测试将连接本地 9200", e);
            return null;
        }
    }

    @DynamicPropertySource
    static void elasticsearchProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.elasticsearch.uris",
                () -> ELASTIC == null ? "http://127.0.0.1:9200"
                        : "http://" + ELASTIC.getHost() + ":" + ELASTIC.getMappedPort(9200));
    }
}