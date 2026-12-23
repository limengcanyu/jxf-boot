package org.asura.mybatisplus.druid.multi.datasource.testsupport;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * 多数据源集成测试基座：起三个真实 MySQL 容器，一个库一个容器。
 *
 * <p>为什么不是一个容器三个库：容器里给的是普通账号，只在初始库上有权限，
 * 让它 `CREATE DATABASE` 会被拒；而一个库塞三套表又会和本模块"三个物理库"的语义对不上。
 * 三个容器各自是独立 server，`companyService` 打到公司库时不可能读到 `t_user`，
 * 路由失效会立刻红。
 *
 * <p>容器是 JVM 级单例（静态字段 + 手动 {@code start()}），Docker 不可用时整类跳过。
 * 子类用 {@link #registerDataSources} 注入三个 URL，并给一个 dataset 标记：
 * 不同标记会让 Spring 建不同的上下文，从而每个测试类启动时重跑 {@code DataSourceInitializer}，
 * 把种子数据恢复成干净状态。
 */
@Testcontainers(disabledWithoutDocker = true)
public abstract class AbstractMultiDataSourceIT {

    /** 与仓库其它模块保持一致的镜像版本。 */
    protected static final String IMAGE = "mysql:8.4";

    private static final Logger log = LoggerFactory.getLogger(AbstractMultiDataSourceIT.class);

    private static final MySQLContainer USER = start("用户库");

    private static final MySQLContainer COMPANY = start("公司库");

    private static final MySQLContainer ORDER = start("订单库");

    private static MySQLContainer start(String label) {
        try {
            MySQLContainer container = new MySQLContainer(DockerImageName.parse(IMAGE))
                    .withDatabaseName("asura_it")
                    .withUsername("asura")
                    .withPassword("asura");
            container.start();
            return container;
        } catch (RuntimeException e) {
            log.error("{}容器启动失败，测试将连接本地 3306 的 asura_it", label, e);
            return null;
        }
    }

    protected static String userUrl() {
        return url(USER);
    }

    protected static String companyUrl() {
        return url(COMPANY);
    }

    protected static String orderUrl() {
        return url(ORDER);
    }

    protected static String username() {
        return USER == null ? "root" : USER.getUsername();
    }

    protected static String password() {
        return USER == null ? "PassW0rd321" : USER.getPassword();
    }

    /**
     * 把三个库的连接信息写进 {@code asura.datasource.*}。
     *
     * @param dataset 测试类标记，只用来让每个 IT 拿到独立上下文（每次启动都会重跑建表脚本）
     */
    protected static void registerDataSources(DynamicPropertyRegistry registry, String dataset) {
        registry.add("asura.datasource.user.url", AbstractMultiDataSourceIT::userUrl);
        registry.add("asura.datasource.user.username", AbstractMultiDataSourceIT::username);
        registry.add("asura.datasource.user.password", AbstractMultiDataSourceIT::password);
        registry.add("asura.datasource.company.url", AbstractMultiDataSourceIT::companyUrl);
        registry.add("asura.datasource.company.username", AbstractMultiDataSourceIT::username);
        registry.add("asura.datasource.company.password", AbstractMultiDataSourceIT::password);
        registry.add("asura.datasource.order.url", AbstractMultiDataSourceIT::orderUrl);
        registry.add("asura.datasource.order.username", AbstractMultiDataSourceIT::username);
        registry.add("asura.datasource.order.password", AbstractMultiDataSourceIT::password);
        registry.add("asura.test.dataset", () -> dataset);
        // IT 之间靠"每次重启把种子数据恢复干净"隔离，所以这里必须显式打开重置；
        // 生产默认关（脚本幂等，不清库）
        registry.add("asura.datasource.reset-on-startup", () -> "true");
    }

    private static String url(MySQLContainer container) {
        if (container == null) {
            return "jdbc:mysql://127.0.0.1:3306/asura_it"
                    + "?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true"
                    + "&serverTimezone=Asia/Shanghai&characterEncoding=utf8";
        }
        return container.getJdbcUrl()
                + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai&characterEncoding=utf8";
    }
}