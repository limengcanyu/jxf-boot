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
        return ContainerSupport.tryStart(() -> new GenericContainer<>(DockerImageName.parse(IMAGE))
                        .withEnv("discovery.type", "single-node")
                        .withEnv("xpack.security.enabled", "false")
                        // 512m 在 ES 9 上不够：实测（本机 32G、同一台机器还跑着一堆别的容器）
                        // 索引建得出来但分片永远不 active，bulk 写入报 "primary shard is not active Timeout: [1m]"，
                        // 整个模块的 IT 全红。1g 起步就能稳定 green，别为了省内存调回去。
                        .withEnv("ES_JAVA_OPTS", "-Xms1g -Xmx1g")
                        .withExposedPorts(9200)
                        // 首次启动要写系统索引，给足时间，否则 CI 上偶发超时
                        // 关掉磁盘水位：宿主机 Docker 虚拟盘常年 90%+（这里实测 98%），
                        // ES 到 flood 水位就拒绝分配分片，索引直接 red，任何写入都回
                        // "primary shard is not active Timeout: [1m]"——整个模块的 IT 无缘无故全红。
                        // 一次性测试容器不在乎数据安全，把闸门关掉才能测到应用逻辑。
                        .withCommand("elasticsearch", "-Ecluster.routing.allocation.disk.threshold_enabled=false")
                        .withStartupTimeout(Duration.ofMinutes(3)),
                "Elasticsearch 容器(" + IMAGE + ")", log);
    }

    @DynamicPropertySource
    static void elasticsearchProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.elasticsearch.uris", () -> ContainerSupport.valueOr(ELASTIC,
                () -> "http://" + ELASTIC.getHost() + ":" + ELASTIC.getMappedPort(9200),
                "http://127.0.0.1:9200"));
    }
}