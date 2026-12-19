package org.asura.mybatisplus.druid.dynamic.datasource.testsupport;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * 租户库测试基座：一个 MySQL 实例，每个租户一个 database。
 *
 * <p>为什么不是三个容器：本模块的“多租户”是同一个实例里的多个库，不是三个独立 server。
 * 一个容器 + 按 dataset 前缀区分库名（{@code it_route_platform}、{@code it_admin_tenant_a}），
 * 既贴近真实形态，也不会让每个 IT 类各起一套池子。
 *
 * <p>用 root 起池：运行时开租户要 {@code CREATE DATABASE}，租户账号没有这个权限。
 * 生产上这个动作属于运维接口，不该用业务账号。容器是 JVM 级单例，Docker 不可用时整类跳过。
 */
@Testcontainers(disabledWithoutDocker = true)
public abstract class AbstractTenantIT {

    /** 容器镜像，子类可覆盖。 */
    protected static final String IMAGE = "mysql:8.4";

    private static final String QUERY = "?createDatabaseIfNotExist=true&useUnicode=true&characterEncoding=utf8"
            + "&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false";

    private static final Logger log = LoggerFactory.getLogger(AbstractTenantIT.class);

    private static final MySQLContainer MYSQL = startContainer();

    private static MySQLContainer startContainer() {
        try {
            MySQLContainer container = new MySQLContainer(DockerImageName.parse(IMAGE))
                    .withDatabaseName("platform")
                    .withUsername("root")
                    .withPassword("asura")
                    .withEnv("MYSQL_ROOT_HOST", "%")
                    // macOS 上同时跑多个 MySQL 容器时 InnoDB 原生 AIO 会 EAGAIN，关掉更稳
                    .withCommand("mysqld", "--innodb-use-native-aio=0");
            container.start();
            return container;
        } catch (RuntimeException e) {
            log.error("MySQL 容器启动失败，测试将连接本地 3306", e);
            return null;
        }
    }

    /** 每个库一个 URL；库不存在时由 MySQL 驱动自动建（{@code createDatabaseIfNotExist}）。 */
    protected static String jdbcUrl(String database) {
        return baseUrl() + database + QUERY;
    }

    protected static String username() {
        return "root";
    }

    protected static String password() {
        return MYSQL == null ? "PassW0rd321" : "asura";
    }

    /**
     * 注入三个内置租户库的连接，并把运行时开库模板指向 {@code <dataset>_{tenant}}。
     *
     * <p>dataset 按 IT 类区分，保证同一个容器里不同测试类的库互不干扰。
     */
    protected static void registerTenantDataSources(DynamicPropertyRegistry registry, String dataset) {
        List.of("platform", "tenant_a", "tenant_b").forEach(key -> {
            String property = "spring.datasource.dynamic.datasource." + key;
            registry.add(property + ".url", () -> jdbcUrl(dataset + "_" + key));
            registry.add(property + ".username", AbstractTenantIT::username);
            registry.add(property + ".password", AbstractTenantIT::password);
        });
        registry.add("asura.tenant.url-template", () -> jdbcUrl(dataset + "_{tenant}"));
        // 运行时开库用的是 asura.tenant.* 这组账号，不是 spring.datasource.dynamic.*
        registry.add("asura.tenant.username", AbstractTenantIT::username);
        registry.add("asura.tenant.password", AbstractTenantIT::password);
    }

    private static String baseUrl() {
        return MYSQL == null
                ? "jdbc:mysql://127.0.0.1:3306/"
                : "jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(3306) + "/";
    }
}
