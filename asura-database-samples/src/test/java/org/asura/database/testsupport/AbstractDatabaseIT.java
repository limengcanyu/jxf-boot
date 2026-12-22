package org.asura.database.testsupport;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * IT 的 MySQL 基座：一个实例、多个 database，四套实现各用自己的库。
 *
 * <p>四种实现是四个 Spring 上下文，会在同一个 JVM 里并存；库名不隔离的话，
 * {@code schema.sql} 的 DROP/CREATE 会互相把对方的表删掉。
 *
 * <p>容器 JVM 级单例；Docker 不可用时回落到本机 3306（见 README 的 docker run）。
 * 库在这里统一建好：R2DBC 的连接串没有 {@code createDatabaseIfNotExist} 这种 JDBC 参数。
 */
@Testcontainers(disabledWithoutDocker = true)
public abstract class AbstractDatabaseIT {

    private static final Logger log = LoggerFactory.getLogger(AbstractDatabaseIT.class);

    private static final String IMAGE = "mysql:8.4";

    private static final String LOCAL_HOST = "127.0.0.1";

    private static final int LOCAL_PORT = 3306;

    private static final String USERNAME = "root";

    private static final String PASSWORD = "PassW0rd321";

    private static final List<String> DATABASES = List.of("it_jdbc", "it_jpa", "it_jooq", "it_r2dbc", "it_r2dbc_api", "it_api");

    private static final MySQLContainer MYSQL = startContainer();

    static {
        ensureDatabases();
    }

    private static MySQLContainer startContainer() {
        try {
            MySQLContainer container = new MySQLContainer(DockerImageName.parse(IMAGE))
                    .withDatabaseName("asura_samples")
                    .withUsername(USERNAME)
                    .withPassword(PASSWORD)
                    .withEnv("MYSQL_ROOT_HOST", "%")
                    // macOS 上多容器并存时 InnoDB 的 native AIO 抢不到 io 槽位
                    .withCommand("mysqld", "--innodb-use-native-aio=0");
            container.start();
            return container;
        } catch (RuntimeException e) {
            log.error("MySQL 容器启动失败，IT 将连接本机 3306", e);
            return null;
        }
    }

    private static void ensureDatabases() {
        String serverUrl = baseUrl() + "mysql?useSSL=false&allowPublicKeyRetrieval=true";
        try (Connection connection = DriverManager.getConnection(serverUrl, username(), password());
                Statement statement = connection.createStatement()) {
            for (String database : DATABASES) {
                statement.execute("CREATE DATABASE IF NOT EXISTS " + database);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("初始化 IT 数据库失败：" + serverUrl, e);
        }
    }

    protected static String jdbcUrl(String database) {
        return baseUrl() + database + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC";
    }

    protected static String r2dbcUrl(String database) {
        return "r2dbc:mysql://" + host() + ":" + port() + "/" + database
                + "?sslMode=DISABLED&serverZoneId=Asia/Shanghai";
    }

    protected static void registerJdbc(DynamicPropertyRegistry registry, String database) {
        registry.add("spring.datasource.url", () -> jdbcUrl(database));
        registry.add("spring.datasource.username", AbstractDatabaseIT::username);
        registry.add("spring.datasource.password", AbstractDatabaseIT::password);
    }

    protected static void registerR2dbc(DynamicPropertyRegistry registry, String database) {
        registry.add("spring.r2dbc.url", () -> r2dbcUrl(database));
        registry.add("spring.r2dbc.username", AbstractDatabaseIT::username);
        registry.add("spring.r2dbc.password", AbstractDatabaseIT::password);
    }

    protected static String username() {
        return USERNAME;
    }

    protected static String password() {
        return PASSWORD;
    }

    private static String baseUrl() {
        return "jdbc:mysql://" + host() + ":" + port() + "/";
    }

    private static String host() {
        return MYSQL == null ? LOCAL_HOST : MYSQL.getHost();
    }

    private static int port() {
        return MYSQL == null ? LOCAL_PORT : MYSQL.getMappedPort(3306);
    }
}
