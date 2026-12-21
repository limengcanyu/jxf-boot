package org.asura.test.container;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * RabbitMQ 容器测试基类。
 *
 * <p>用带 management 插件的镜像，排查问题时可以直接开 15672 看队列堆积。</p>
 *
 * <p>容器是 JVM 级单例，Docker 不可用时跳过（原因见 {@link AbstractRedisIntegrationTest}）。</p>
 */
@Testcontainers(disabledWithoutDocker = true)
public abstract class AbstractRabbitIntegrationTest {

    private static final Logger log = LoggerFactory.getLogger(AbstractRabbitIntegrationTest.class);

    private static final RabbitMQContainer RABBIT = startContainer();

    private static RabbitMQContainer startContainer() {
        RabbitMQContainer container = ContainerSupport.tryStart(
                () -> new RabbitMQContainer(DockerImageName.parse("rabbitmq:4-management")),
                "RabbitMQ 容器(rabbitmq:4-management)", log);
        if (container != null && !awaitAmqp(container, Duration.ofSeconds(90))) {
            throw new IllegalStateException("RabbitMQ 容器已映射端口但 AMQP 不可用，最近日志:\n"
                    + container.getLogs());
        }
        return container;
    }

    /**
     * 等 AMQP 端口真的能连上。
     *
     * <p>Testcontainers 的等待策略只保证"容器进程起来了"，实测过一种情况：日志里已经写着
     * {@code Container started}，随后容器退出，四个 IT 各自刷一堆
     * {@code Connection refused (connect failed)}，加起来 94 行连接拒绝，真正的原因（容器没了）
     * 一个字都没有。这里先自己做一次真实连接探测，容器中途退出就把它自己的日志抛出来。</p>
     */
    private static boolean awaitAmqp(RabbitMQContainer container, Duration timeout) {
        Instant deadline = Instant.now().plus(timeout);
        while (Instant.now().isBefore(deadline)) {
            if (!container.isRunning()) {
                log.error("RabbitMQ 容器启动后已退出，日志:\n{}", container.getLogs());
                return false;
            }
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(container.getHost(),
                        container.getMappedPort(5672)), 2_000);
                return true;
            } catch (IOException e) {
                log.debug("AMQP 端口还没就绪，稍后重试: {}", e.getMessage());
            }
            try {
                Thread.sleep(1_000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        log.error("RabbitMQ 等 AMQP 就绪超过 {} 秒，最近日志:\n{}", timeout, container.getLogs());
        return false;
    }

    @DynamicPropertySource
    static void rabbitProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.rabbitmq.host",
                () -> ContainerSupport.valueOr(RABBIT, () -> RABBIT.getHost(), "127.0.0.1"));
        registry.add("spring.rabbitmq.port", () -> ContainerSupport.valueOr(RABBIT,
                () -> String.valueOf(RABBIT.getMappedPort(5672)), "5672"));
        registry.add("spring.rabbitmq.username",
                () -> ContainerSupport.valueOr(RABBIT, () -> RABBIT.getAdminUsername(), "guest"));
        registry.add("spring.rabbitmq.password",
                () -> ContainerSupport.valueOr(RABBIT, () -> RABBIT.getAdminPassword(), "guest"));
    }
}
