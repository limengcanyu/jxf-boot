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
        return ContainerSupport.tryStart(
                () -> new RabbitMQContainer(DockerImageName.parse("rabbitmq:4-management")),
                "RabbitMQ 容器(rabbitmq:4-management)", log);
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
