package org.asura.mybatisplus.sharding.jdbc.testsupport;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * 分片 IT 的容器基座：一个 MySQL 实例，每个物理分片一个库（ds_0 → {@code <dataset>_0}）。
 *
 * <p>为什么不是两个容器：本模块演示的是"分片节点"，节点名 ds_0/ds_1 可以落在同一实例的不同库上，
 * 一个容器就够；真按两台机器部署时，只要把 {@code asura.sharding.data-sources.*.url} 指过去，
 * 规则文件一个字都不用改。
 *
 * <p>用 root 建池：URL 上的 {@code createDatabaseIfNotExist} 需要 CREATE 权限，业务账号没有。
 * 容器是 JVM 级单例，Docker 不可用时回落到本机 3306（见 {@code README} 的 docker run）。
 */
@Testcontainers(disabledWithoutDocker = true)
public abstract class AbstractShardingIT {

    private static final Logger log = LoggerFactory.getLogger(AbstractShardingIT.class);

    private static final String IMAGE = "mysql:8.4";

    private static final String LOCAL_URL = "jdbc:mysql://127.0.0.1:3306/";

    private static final String LOCAL_USERNAME = "root";

    private static final String LOCAL_PASSWORD = "PassW0rd321";

    private static final MySQLContainer MYSQL = startContainer();

    private static MySQLContainer startContainer() {
        try {
            MySQLContainer container = new MySQLContainer(DockerImageName.parse(IMAGE))
                    .withUsername(LOCAL_USERNAME)
                    .withPassword("asura")
                    .withEnv("MYSQL_ROOT_HOST", "%")
                    // macOS 上多容器并存时 InnoDB 的 native AIO 会抢不到 io 槽位，容器直接起不来
                    .withCommand("mysqld", "--innodb-use-native-aio=0");
            container.start();
            return container;
        } catch (RuntimeException e) {
            log.error("MySQL 容器启动失败，IT 将连接本机 3306", e);
            return null;
        }
    }

    /**
     * 注入两个物理库的连接信息。{@code dataset} 用来隔离不同 IT 的库名，
     * 避免共享同一实例时互相看到对方的表。
     */
    protected static void registerShardingDataSources(DynamicPropertyRegistry registry, String dataset) {
        for (String shard : new String[] {"ds_0", "ds_1"}) {
            String database = dataset + "_" + shard.substring(shard.length() - 1);
            registry.add("asura.sharding.data-sources." + shard + ".url", () -> jdbcUrl(database));
            registry.add("asura.sharding.data-sources." + shard + ".username", AbstractShardingIT::username);
            registry.add("asura.sharding.data-sources." + shard + ".password", AbstractShardingIT::password);
            registry.add("asura.sharding.data-sources." + shard + ".driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
        }
    }

    private static String jdbcUrl(String database) {
        String base = MYSQL == null ? LOCAL_URL : MYSQL.getJdbcUrl().substring(0,
                MYSQL.getJdbcUrl().lastIndexOf('/') + 1);
        return base + database + "?createDatabaseIfNotExist=true&useSSL=false"
                + "&allowPublicKeyRetrieval=true&serverTimezone=UTC";
    }

    private static String username() {
        return MYSQL == null ? LOCAL_USERNAME : MYSQL.getUsername();
    }

    private static String password() {
        return MYSQL == null ? LOCAL_PASSWORD : MYSQL.getPassword();
    }
}