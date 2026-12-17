package org.asura.flowable.testsupport;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * 集成测试基座：JVM 级单例 MySQL 8.4，所有 IT 类共用<b>同一个库</b>。
 *
 * <p>容器不能用 {@code @Container} 注解：建库必须发生在 Spring 解析
 * {@code @DynamicPropertySource} 之前，注解的启动时机保证不了，只能在静态块里显式 {@code start()}。
 * <p>
 * 为什么不再"一类一库"：数据库这边跑两个 Spring 上下文（每个一套 Flowable 引擎、30 张 ACT_* 表、
 * 各自一个连接池）已经够重，一类一库还会让第二、第三次启动额外做一遍建库与 schema 探测；
 * 实测在还跑着其它容器的机器上，第二个类起来时 MySQL 已被掐（{@code Communications link failure}、
 * 之后 {@code Connection refused}），6 条 HTTP 用例每条卡 30 秒后 500。共用一个库、每类结束
 * {@code @DirtiesContext(AFTER_CLASS)} 只留一个上下文，是当前机器上唯一稳定的组合。
 * <p>
 * 若将来浏览器/Docker 资源充裕想恢复隔离，把库名改回按类区分即可，但必须同时确认 MySQL 能扛住
 * 多个上下文并存——不要只看"单类跑绿"。
 */
public abstract class AbstractFlowableIT {

    protected static final String DATABASE = "it_flowable";

    protected static final MySQLContainer<?> MYSQL =
            new MySQLContainer<>(DockerImageName.parse("mysql:8.4"))
                    .withDatabaseName("flowable")
                    .withUsername("root")
                    .withPassword("PassW0rd321")
                    .withEnv("MYSQL_ROOT_HOST", "%")
                    // 测试库数据量极小：把 buffer pool 与 performance_schema 压到最低，
                    // 别让测试容器把 Docker VM 的内存吃穿。
                    .withCommand("--innodb-use-native-aio=0",
                            "--innodb-buffer-pool-size=64M",
                            "--performance-schema=off",
                            "--max-connections=200");

    static {
        MYSQL.start();
    }

    protected static void register(DynamicPropertyRegistry registry) {
        createDatabase();
        registry.add("spring.datasource.url", AbstractFlowableIT::jdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
    }

    protected static String jdbcUrl() {
        return "jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(3306) + "/" + DATABASE
                + "?useUnicode=true&characterEncoding=utf8&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai";
    }

    private static void createDatabase() {
        String rootUrl = "jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(3306)
                + "/?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai";
        try (Connection connection = DriverManager.getConnection(rootUrl, MYSQL.getUsername(), MYSQL.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE IF NOT EXISTS `" + DATABASE + "` "
                    + "DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        } catch (SQLException e) {
            throw new IllegalStateException("建库失败: " + DATABASE, e);
        }
    }
}
