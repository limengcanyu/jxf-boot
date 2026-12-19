package org.asura.test.container;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * Redis 容器测试基类。
 *
 * <p>用法：测试类继承本类并加 {@code @SpringBootTest}，
 * 容器地址会自动注入 {@code spring.data.redis.*}，本地不需要起 Redis。</p>
 *
 * <p>两个关键设计：</p>
 * <ol>
 *   <li><b>JVM 级单例</b>：容器用静态字段手动 start，<b>不要</b>加 {@code @Container}。
 *       加了 {@code @Container} 会变成"每个测试类启动一次、类结束就停"，
 *       而 Spring 的 ApplicationContext 是按配置缓存的，第二个测试类会复用指向已停止容器的老上下文，
 *       报 {@code Connection reset}。容器由 Testcontainers 的 Ryuk 在 JVM 退出时回收。</li>
 *   <li><b>Docker 不可用则跳过</b>：{@code @Testcontainers(disabledWithoutDocker = true)} 让测试跳过而不是失败。</li>
 * </ol>
 */
@Testcontainers(disabledWithoutDocker = true)
public abstract class AbstractRedisIntegrationTest {

    protected static final int REDIS_PORT = 6379;

    private static final Logger log = LoggerFactory.getLogger(AbstractRedisIntegrationTest.class);

    /** JVM 内共享，故意不加 @Container（见类注释）。 */
    private static final GenericContainer<?> REDIS = startContainer();

    private static GenericContainer<?> startContainer() {
        // 软失败 + 日志的语义在 ContainerSupport 里，那里有单测；这里只描述"起一个什么"
        return ContainerSupport.tryStart(
                () -> new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(REDIS_PORT),
                "Redis 容器(redis:7-alpine)", log);
    }

    protected static boolean isDockerAvailable() {
        return REDIS != null;
    }

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host",
                () -> ContainerSupport.valueOr(REDIS, () -> REDIS.getHost(), "127.0.0.1"));
        registry.add("spring.data.redis.port", () -> ContainerSupport.valueOr(REDIS,
                () -> String.valueOf(REDIS.getMappedPort(REDIS_PORT)), String.valueOf(REDIS_PORT)));
    }
}