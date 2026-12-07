package org.asura.test.container;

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
        try {
            RabbitMQContainer container = new RabbitMQContainer(DockerImageName.parse("rabbitmq:4-management"));
            container.start();
            return container;
        } catch (RuntimeException e) {
            log.error("RabbitMQ 容器启动失败，测试将连接本地 5672", e);
            return null;
        }
    }

    @DynamicPropertySource
    static void rabbitProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.rabbitmq.host", () -> RABBIT == null ? "127.0.0.1" : RABBIT.getHost());
        registry.add("spring.rabbitmq.port",
                () -> RABBIT == null ? "5672" : String.valueOf(RABBIT.getMappedPort(5672)));
        registry.add("spring.rabbitmq.username", () -> RABBIT == null ? "guest" : RABBIT.getAdminUsername());
        registry.add("spring.rabbitmq.password", () -> RABBIT == null ? "guest" : RABBIT.getAdminPassword());
    }
}
