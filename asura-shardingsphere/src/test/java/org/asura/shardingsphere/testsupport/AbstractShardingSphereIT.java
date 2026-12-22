package org.asura.shardingsphere.testsupport;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * 分片规格 IT 的容器基座：一个 MySQL 实例，各规格按需建库。
 *
 * <p>五套规格（只分表 / 只分库 / 分库分表 / 读写分离 / 字段加密）都是"同一实例里的若干库"，
 * 因为本模块演示的是规则差异而不是机器差异；真上线时把 {@code asura.sharding.data-sources.*.url}
 * 指到不同实例即可，规则文件不用动。
 *
 * <p>用 root 起池：URL 上的 {@code createDatabaseIfNotExist} 要 CREATE 权限。
 * 容器 JVM 级单例，Docker 不可用时回落到本机 3306（见 {@code README} 的 docker run）。
 */
@Testcontainers(disabledWithoutDocker = true)
public abstract class AbstractShardingSphereIT {

    private static final Logger log = LoggerFactory.getLogger(AbstractShardingSphereIT.class);

    private static final String IMAGE = "mysql:8.4";

    private static final String LOCAL_BASE_URL = "jdbc:mysql://127.0.0.1:3306/";

    private static final String LOCAL_USERNAME = "root";

    private static final String LOCAL_PASSWORD = "PassW0rd321";

    private static final MySQLContainer MYSQL = startContainer();

    private static MySQLContainer startContainer() {
        try {
            MySQLContainer container = new MySQLContainer(DockerImageName.parse(IMAGE))
                    .withUsername(LOCAL_USERNAME)
                    .withPassword("asura")
                    .withEnv("MYSQL_ROOT_HOST", "%")
                    // macOS 上多容器并存时 InnoDB 的 native AIO 抢不到 io 槽位，容器直接起不来
                    .withCommand("mysqld", "--innodb-use-native-aio=0");
            container.start();
            return container;
        } catch (RuntimeException e) {
            log.error("MySQL 容器启动失败，IT 将连接本机 3306", e);
            return null;
        }
    }

    /**
     * 注入一个物理数据源。{@code database} 由 URL 自动创建，所以每个 IT 用自己的库名就能互不干扰。
     */
    protected static void registerDataSource(DynamicPropertyRegistry registry, String name, String database) {
        String prefix = "asura.sharding.data-sources." + name + ".";
        registry.add(prefix + "url", () -> baseUrl() + database
                + "?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&connectionTimeZone=LOCAL");
        registry.add(prefix + "username", AbstractShardingSphereIT::username);
        registry.add(prefix + "password", AbstractShardingSphereIT::password);
        registry.add(prefix + "driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
    }

    /** 逻辑库名不能撞：同一个 JVM 里多个上下文并存时，ShardingSphere 会按逻辑库名注册元数据。 */
    protected static void registerDatabaseName(DynamicPropertyRegistry registry, String databaseName) {
        registry.add("asura.sharding.database-name", () -> databaseName);
    }

    private static String baseUrl() {
        if (MYSQL == null) {
            return LOCAL_BASE_URL;
        }
        String url = MYSQL.getJdbcUrl();
        return url.substring(0, url.lastIndexOf('/') + 1);
    }

    private static String username() {
        return MYSQL == null ? LOCAL_USERNAME : MYSQL.getUsername();
    }

    private static String password() {
        return MYSQL == null ? LOCAL_PASSWORD : MYSQL.getPassword();
    }
}