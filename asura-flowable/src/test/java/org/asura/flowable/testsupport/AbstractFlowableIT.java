package org.asura.flowable.testsupport;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * 集成测试基座：JVM 级单例 MySQL 8.4，每个 IT 类一个独立库。
 *
 * <p>容器不能用 {@code @Container} 注解：建库必须发生在 Spring 解析
 * {@code @DynamicPropertySource} 之前，注解的启动时机保证不了，只能在静态块里显式 {@code start()}。
 * 各 IT 类在自己的静态块里调 {@link #register}，库名按类区分，避免 Flowable 的 ACT_* 表互相踩。
 */
public abstract class AbstractFlowableIT {

    protected static final MySQLContainer<?> MYSQL =
            new MySQLContainer<>(DockerImageName.parse("mysql:8.4"))
                    .withDatabaseName("flowable")
                    .withUsername("root")
                    .withPassword("PassW0rd321")
                    .withEnv("MYSQL_ROOT_HOST", "%")
                    .withCommand("--innodb-use-native-aio=0");

    static {
        MYSQL.start();
    }

    protected static void register(DynamicPropertyRegistry registry, String database) {
        createDatabase(database);
        registry.add("spring.datasource.url", () -> jdbcUrl(database));
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
    }

    protected static String jdbcUrl(String database) {
        return "jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(3306) + "/" + database
                + "?useUnicode=true&characterEncoding=utf8&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai";
    }

    private static void createDatabase(String database) {
        String rootUrl = "jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(3306)
                + "/?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai";
        try (Connection connection = DriverManager.getConnection(rootUrl, MYSQL.getUsername(), MYSQL.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE IF NOT EXISTS `" + database + "` "
                    + "DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        } catch (SQLException e) {
            throw new IllegalStateException("建库失败: " + database, e);
        }
    }
}
