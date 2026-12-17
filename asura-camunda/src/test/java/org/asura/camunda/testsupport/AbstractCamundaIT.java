package org.asura.camunda.testsupport;

import org.junit.jupiter.api.Tag;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.MySQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * IT 基座：一个 JVM 级 MySQL 容器，所有 IT 类共用<b>同一个库</b>。
 * <p>
 * 为什么不再"一上下文一库"：Camunda 判断"表是否已建"的探测不按库过滤——只要同一实例的
 * 任意库里有 {@code ACT_GE_PROPERTY}，它就认定"已建、跳过 create"，转头在本库查这张表，
 * 报 {@code Table 'it_camunda_xxx.ACT_GE_PROPERTY' doesn't exist}。
 * 于是共用容器时只有第一个上下文能侥幸建表，后两个必挂；改成一类一容器虽能绕过，
 * 但三套 MySQL 8.4 并行时实测连接会在中途被掐（order 类报 Communications link failure），
 * 起容器也白白多花两分钟。
 * 共用一个库则不存在"探测落到别的库"：表就在这儿，第二个上下文走 Camunda 的升级校验，
 * 版本一致即通过。JPA 的 {@code create-drop} 会在每个上下文重建业务表，但每个测试类
 * 都自己造数据，类间没有共享数据依赖。
 */
@Tag("integration")
public abstract class AbstractCamundaIT {

    protected static final String USERNAME = "root";
    protected static final String PASSWORD = "PassW0rd321";
    protected static final String DATABASE = "it_camunda";

    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("asura_camunda")
            .withUsername(USERNAME)
            .withPassword(PASSWORD)
            .withEnv("MYSQL_ROOT_HOST", "%")
            // 测试库数据量极小，把 buffer pool 与 performance_schema 压到最低，
            // 避免在一台还跑着其它容器的机器上把 Docker VM 内存吃穿（表现为 mysqld 被掐、连接直接 refused）。
            .withCommand("--innodb-use-native-aio=0",
                    "--innodb-buffer-pool-size=64M",
                    "--performance-schema=off",
                    "--max-connections=200");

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

    protected static void register(DynamicPropertyRegistry registry) {
        if (CONTAINER_READY) {
            createDatabase();
        }
        registry.add("spring.datasource.url", AbstractCamundaIT::jdbcUrl);
        registry.add("spring.datasource.username", () -> CONTAINER_READY ? MYSQL.getUsername() : USERNAME);
        registry.add("spring.datasource.password", () -> CONTAINER_READY ? MYSQL.getPassword() : PASSWORD);
        // 覆盖 application-dev.yml 里的 asura_camunda：测试连的是 it_camunda。
        // 属性名是 schema-name（写 camunda.bpm.database.schema 绑不上、静默忽略），
        // 且 starter 要求表前缀以 "schema." 开头成对出现，否则启动即抛
        // ProcessEngineException: When setting a schema the prefix has to be schema + '.'。
        registry.add("camunda.bpm.database.schema-name", () -> DATABASE);
        registry.add("camunda.bpm.database.table-prefix", () -> DATABASE + ".");
    }

    private static String jdbcUrl() {
        if (CONTAINER_READY) {
            return MYSQL.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + DATABASE + "$1");
        }
        return "jdbc:mysql://127.0.0.1:3306/" + DATABASE
                + "?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai";
    }

    private static void createDatabase() {
        try (Connection connection = DriverManager.getConnection(
                MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE IF NOT EXISTS " + DATABASE + " CHARACTER SET utf8mb4");
        } catch (SQLException ex) {
            throw new IllegalStateException("创建测试库失败：" + DATABASE, ex);
        }
    }
}
