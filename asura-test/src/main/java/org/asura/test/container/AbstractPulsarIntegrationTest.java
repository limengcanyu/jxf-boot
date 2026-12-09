package org.asura.test.container;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.pulsar.PulsarContainer;
import org.testcontainers.utility.DockerImageName;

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
        try {
            PulsarContainer container = new PulsarContainer(DockerImageName.parse(PULSAR_IMAGE));
            container.start();
            return container;
        } catch (RuntimeException e) {
            log.error("Pulsar 容器启动失败，测试将连接本地 6650", e);
            return null;
        }
    }

    @DynamicPropertySource
    static void pulsarProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.pulsar.client.service-url",
                () -> PULSAR == null ? "pulsar://127.0.0.1:6650" : PULSAR.getPulsarBrokerUrl());
        registry.add("spring.pulsar.admin.service-url",
                () -> PULSAR == null ? "http://127.0.0.1:8080" : PULSAR.getHttpServiceUrl());
    }

    /**
     * broker 的 HTTP 管理端点，排查时用它直接看 topic、订阅、backlog。
     */
    protected static String httpServiceUrl() {
        return PULSAR == null ? "http://127.0.0.1:8080" : PULSAR.getHttpServiceUrl();
    }
}