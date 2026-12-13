package org.asura.camunda.testsupport;

import org.junit.jupiter.api.Tag;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.MySQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * IT 基座：一个 JVM 级 MySQL 实例，每个 Spring 上下文一个独立库。
 * <p>
 * 为什么一上下文一库：Camunda 的 {@code schema-update=true} 会建/升 30 张 {@code ACT_*} 表，
 * JPA 的 {@code create-drop} 会删业务表；两个上下文共用库时互相拆台，表现为随机 500 或表不存在。
 * 容器在静态块里显式 {@code start()}：建库必须早于 Spring 解析 {@code @DynamicPropertySource}。
 */
@Tag("integration")
public abstract class AbstractCamundaIT {

    protected static final String USERNAME = "root";
    protected static final String PASSWORD = "PassW0rd321";

    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("asura_camunda")
            .withUsername(USERNAME)
            .withPassword(PASSWORD)
            .withEnv("MYSQL_ROOT_HOST", "%")
            .withCommand("--innodb-use-native-aio=0");

    private static final boolean CONTAINER_READY;

    static {
        boolean ready = false;
        try {
            MYSQL.start();
            ready = true;
        } catch (RuntimeException ex) {
            System.err.println("[AbstractCamundaIT] Docker 不可用，回落到本机 MySQL：" + ex.getMessage());
        }
        CONTAINER_READY = ready;
    }

    protected static String jdbcUrl(String database) {
        if (CONTAINER_READY) {
            return MYSQL.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + database + "$1");
        }
        return "jdbc:mysql://127.0.0.1:3306/" + database
                + "?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai";
    }

    protected static String username() {
        return CONTAINER_READY ? MYSQL.getUsername() : USERNAME;
    }

    protected static String password() {
        return CONTAINER_READY ? MYSQL.getPassword() : PASSWORD;
    }

    protected static void register(DynamicPropertyRegistry registry, String database) {
        if (CONTAINER_READY) {
            createDatabase(database);
        }
        registry.add("spring.datasource.url", () -> jdbcUrl(database));
        registry.add("spring.datasource.username", AbstractCamundaIT::username);
        registry.add("spring.datasource.password", AbstractCamundaIT::password);
        // MySQL 的元数据里 schema=null、库名在 catalog；Camunda 查"表是否存在"时若 schema 也为 null，
        // 会扫到同实例的其它库（ACT_GE_PROPERTY 明明只建在另一个库），从而跳过建表。
        // 显式声明 databaseSchema，让探测与建表都落在本库。
        registry.add("camunda.bpm.database.schema", () -> database);
    }

    private static void createDatabase(String database) {
        try (Connection connection = DriverManager.getConnection(
                MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE IF NOT EXISTS " + database + " CHARACTER SET utf8mb4");
        } catch (SQLException ex) {
            throw new IllegalStateException("创建测试库失败：" + database, ex);
        }
    }
}