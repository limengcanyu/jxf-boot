package org.asura.test.container;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * PostgreSQL 容器测试基类。
 *
 * <p>用法：测试类继承本类并加 {@code @SpringBootTest}，数据源自动指向容器，
 * 本地不需要装 PostgreSQL；建表脚本由模块自己的 Flyway 迁移执行。</p>
 *
 * <p>容器是 JVM 级单例，Docker 不可用时跳过（原因见 {@link AbstractRedisIntegrationTest}）。</p>
 */
@Testcontainers(disabledWithoutDocker = true)
public abstract class AbstractPostgresIntegrationTest {

    protected static final String DATABASE = "asura_test";
    protected static final String USERNAME = "asura";
    protected static final String PASSWORD = "asura";

    private static final Logger log = LoggerFactory.getLogger(AbstractPostgresIntegrationTest.class);

    private static final PostgreSQLContainer POSTGRES = startContainer();

    private static PostgreSQLContainer startContainer() {
        return ContainerSupport.tryStart(
                () -> new PostgreSQLContainer(DockerImageName.parse("postgres:18-alpine"))
                        .withDatabaseName(DATABASE)
                        .withUsername(USERNAME)
                        .withPassword(PASSWORD),
                "PostgreSQL 容器(postgres:18-alpine)", log);
    }

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> ContainerSupport.valueOr(POSTGRES,
                () -> POSTGRES.getJdbcUrl(), "jdbc:postgresql://127.0.0.1:5432/" + DATABASE));
        registry.add("spring.datasource.username",
                () -> ContainerSupport.valueOr(POSTGRES, () -> POSTGRES.getUsername(), USERNAME));
        registry.add("spring.datasource.password",
                () -> ContainerSupport.valueOr(POSTGRES, () -> POSTGRES.getPassword(), PASSWORD));
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }
}