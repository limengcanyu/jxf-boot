package org.asura.test.container;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.neo4j.Neo4jContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Neo4j 容器测试基类。
 *
 * <p>用法：测试类继承本类并加 {@code @SpringBootTest}，容器地址会自动注入
 * {@code spring.neo4j.*}，本地不需要起 Neo4j。</p>
 *
 * <p>两个关键设计同其他容器基类：</p>
 * <ol>
 *   <li><b>JVM 级单例</b>：容器用静态字段手动 start，<b>不要</b>加 {@code @Container}。
 *       加了会变成"每个测试类启动一次、类结束就停"，而 Spring 的 ApplicationContext 是按配置缓存的，
 *       第二个测试类会复用指向已停止容器的老上下文，报连接被重置。</li>
 *   <li><b>Docker 不可用则跳过</b>：{@code @Testcontainers(disabledWithoutDocker = true)}
 *       让测试跳过而不是失败——没装 Docker 的机器上跑 {@code mvn test} 不应该红。</li>
 * </ol>
 *
 * <p>Neo4j 5 强制要求认证，这里显式给一个测试库口令（不是真实凭据），
 * 并通过动态属性覆盖 {@code spring.neo4j.authentication.*}。</p>
 */
@Testcontainers(disabledWithoutDocker = true)
public abstract class AbstractNeo4jIntegrationTest {

    /** 容器内的 bolt 端口。 */
    protected static final int BOLT_PORT = 7687;

    /** 容器内的 HTTP 端口，供需要 Browser/HTTP 接口的用例使用。 */
    protected static final int HTTP_PORT = 7474;

    private static final String ADMIN_PASSWORD = "asura-neo4j";

    private static final Logger log = LoggerFactory.getLogger(AbstractNeo4jIntegrationTest.class);

    /** JVM 内共享，故意不加 @Container（见类注释）。 */
    private static final Neo4jContainer NEO4J = startContainer();

    private static Neo4jContainer startContainer() {
        try {
            Neo4jContainer container = new Neo4jContainer(DockerImageName.parse("neo4j:5.26"))
                    .withAdminPassword(ADMIN_PASSWORD);
            container.start();
            return container;
        } catch (RuntimeException e) {
            // Docker 不可用：返回 null 兜底，正常情况下由 @Testcontainers(disabledWithoutDocker = true) 跳过测试。
            // 但要留日志：万一是有 Docker 而镜像拉不下来，测试会悄悄连本地 7687，只看到一堆连接拒绝却查不到原因。
            log.error("Neo4j 容器启动失败，测试将连接本地 {}", BOLT_PORT, e);
            return null;
        }
    }

    protected static boolean isDockerAvailable() {
        return NEO4J != null;
    }

    @DynamicPropertySource
    static void neo4jProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.neo4j.uri", () -> NEO4J == null
                ? "bolt://localhost:" + BOLT_PORT
                : NEO4J.getBoltUrl());
        registry.add("spring.neo4j.authentication.username", () -> "neo4j");
        registry.add("spring.neo4j.authentication.password", () -> ADMIN_PASSWORD);
    }
}
