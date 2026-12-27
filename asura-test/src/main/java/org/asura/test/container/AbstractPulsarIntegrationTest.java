package org.asura.test.container;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.pulsar.PulsarContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;

/**
 * Pulsar 容器测试基类。
 *
 * <p>Pulsar 没有内存实现，也没有像 RabbitMQ 那样的轻量嵌入式 broker——收发路径只能靠真实 broker 验证，
 * 所以这里起一个 standalone 容器（broker + bookkeeper + zookeeper 三合一）。</p>
 *
 * <p>容器启动比 redis/rabbitmq 慢（首次约 30~60 秒，镜像约 1GB），因此是 JVM 级单例：
 * 同一个测试 JVM 里所有 *IT 共用，不要在测试方法级别起停。</p>
 *
 * <p>Docker 不可用时跳过（原因见 {@link AbstractRedisIntegrationTest}）。</p>
 */
@Testcontainers(disabledWithoutDocker = true)
public abstract class AbstractPulsarIntegrationTest {

    private static final Logger log = LoggerFactory.getLogger(AbstractPulsarIntegrationTest.class);

    /** 与 docker-compose 里脚本对外的镜像保持一致，避免"测试一个版本、本地跑另一个版本"。 */
    public static final String PULSAR_IMAGE = "apachepulsar/pulsar:3.3.2";

    private static final PulsarContainer PULSAR = startContainer();

    private static PulsarContainer startContainer() {
        // 启动超时必须显式给：PulsarContainer 默认只等 30 秒，而 standalone 要起
        // broker + bookkeeper + zookeeper 三个进程，空载 30 秒左右、和 Elasticsearch/Kafka/
        // MongoDB 同时起时 40 秒以上。run 里实测：`Wait strategy failed. Container is removed`，
        // 耗时正好 30.60 秒——超时被 ContainerSupport 的兜底吞掉，表现成"容器为 null"。
        // 同目录的 Elasticsearch / RocketMQ 早已是 3 分钟，这里补上。
        return ContainerSupport.tryStart(
                () -> new PulsarContainer(DockerImageName.parse(PULSAR_IMAGE))
                        .withStartupTimeout(Duration.ofMinutes(3)),
                "Pulsar 容器(" + PULSAR_IMAGE + ")", log);
    }

    @DynamicPropertySource
    static void pulsarProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.pulsar.client.service-url", () -> ContainerSupport.valueOr(PULSAR,
                () -> PULSAR.getPulsarBrokerUrl(), "pulsar://127.0.0.1:6650"));
        registry.add("spring.pulsar.admin.service-url", () -> ContainerSupport.valueOr(PULSAR,
                () -> PULSAR.getHttpServiceUrl(), "http://127.0.0.1:8080"));
    }

    /**
     * broker 的 HTTP 管理端点，排查时用它直接看 topic、订阅、backlog。
     */
    protected static String httpServiceUrl() {
        return ContainerSupport.valueOr(PULSAR, () -> PULSAR.getHttpServiceUrl(), "http://127.0.0.1:8080");
    }
}