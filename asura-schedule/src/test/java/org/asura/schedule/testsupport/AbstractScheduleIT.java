package org.asura.schedule.testsupport;

import org.junit.jupiter.api.Tag;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.MySQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

/**
 * IT 基座：一个 JVM 级 MySQL 实例，每个测试上下文一个独立库。
 * <p>
 * 为什么不是"每个类一个容器"：Quartz 的 {@code QRTZ_*} 建表脚本会先 {@code DROP TABLE}，
 * 多个 Spring 上下文共用同一个库时，后启动的上下文会把前一个正在跑的任务表删掉；
 * 一个实例多库既隔离了 DDL，又只付一次容器启动成本。
 * <p>
 * 容器在静态块里<b>显式 start</b>，而不是用 {@code @Testcontainers} + {@code @Container}：
 * 建库必须发生在 Spring 读取 {@code @DynamicPropertySource} 之前，注解顺序无法保证这一点。
 */
@Tag("integration")
public abstract class AbstractScheduleIT {

    protected static final String USERNAME = "root";
    protected static final String PASSWORD = "PassW0rd321";

    private static final List<String> DATABASES = List.of(
            "it_schedule_store", "it_schedule_api", "it_schedule_job", "it_schedule_trigger", "it_schedule_tz");

    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("asura_schedule")
            .withUsername(USERNAME)
            .withPassword(PASSWORD)
            .withEnv("MYSQL_ROOT_HOST", "%")
            .withCommand("--innodb-use-native-aio=0");

    private static final boolean CONTAINER_READY;

    static {
        boolean ready = false;
        try {
            MYSQL.start();
            for (String database : DATABASES) {
                createDatabase(database);
            }
            ready = true;
        } catch (RuntimeException ex) {
            System.err.println("[AbstractScheduleIT] Docker 不可用，回落到本机 MySQL：" + ex.getMessage());
        }
        CONTAINER_READY = ready;
    }

    /** 有容器用容器，没有（无 Docker）回落到本机 3306，方便开发机上直接跑。 */
    protected static String jdbcUrl(String database) {
        if (CONTAINER_READY) {
            return MYSQL.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + database + "$1");
        }
        return "jdbc:mysql://127.0.0.1:3306/" + database
                + "?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC";
    }

    protected static String username() {
        return CONTAINER_READY ? MYSQL.getUsername() : USERNAME;
    }

    protected static String password() {
        return CONTAINER_READY ? MYSQL.getPassword() : PASSWORD;
    }

    /** 注入数据源三件套；Quartz 与业务共用这一个 DataSource。 */
    protected static void register(DynamicPropertyRegistry registry, String database) {
        registry.add("spring.datasource.url", () -> jdbcUrl(database));
        registry.add("spring.datasource.username", AbstractScheduleIT::username);
        registry.add("spring.datasource.password", AbstractScheduleIT::password);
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