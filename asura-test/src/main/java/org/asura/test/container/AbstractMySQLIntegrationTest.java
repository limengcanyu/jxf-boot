package org.asura.test.container;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/**
 * MySQL 容器测试基类。
 *
 * <p>注入 {@code spring.datasource.*}，业务侧照常写 {@code spring.datasource.url} 的占位符即可，
 * 不需要在测试里感知容器地址。</p>
 *
 * <p>容器是 JVM 级单例，Docker 不可用时跳过（原因见 {@link AbstractRedisIntegrationTest}）。
 * 想换镜像版本在子类里覆盖 {@link #IMAGE}。</p>
 *
 * <p>注意 MySQL 与 H2 的语法差异：{@code bit} / {@code tinyint(2)} / {@code auto_increment}
 * 这类写法 H2 未必认，DDL 请以 MySQL 为准。</p>
 */
@Testcontainers(disabledWithoutDocker = true)
public abstract class AbstractMySQLIntegrationTest {

    /** 容器镜像，子类可覆盖。 */
    protected static final String IMAGE = "mysql:8.4";

    /** 测试库名。 */
    protected static final String DATABASE = "asura_test";

    private static final Logger log = LoggerFactory.getLogger(AbstractMySQLIntegrationTest.class);

    private static final MySQLContainer MYSQL = startContainer();

    private static MySQLContainer startContainer() {
        try {
            MySQLContainer container = new MySQLContainer(org.testcontainers.utility.DockerImageName.parse(IMAGE))
                    .withDatabaseName(DATABASE)
                    .withUsername("asura")
                    .withPassword("asura");
            container.start();
            return container;
        } catch (RuntimeException e) {
            log.error("MySQL 容器启动失败，测试将连接本地 3306", e);
            return null;
        }
    }

    /** 供需要同时连 MySQL 与 MongoDB 的组合基类复用；容器已在类初始化时启动。 */
    protected static MySQLContainer mysql() {
        return MYSQL;
    }

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        if (MYSQL == null) {
            registry.add("spring.datasource.url", () -> "jdbc:mysql://127.0.0.1:3306/" + DATABASE);
            registry.add("spring.datasource.username", () -> "root");
            registry.add("spring.datasource.password", () -> "");
            return;
        }
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
    }
}
