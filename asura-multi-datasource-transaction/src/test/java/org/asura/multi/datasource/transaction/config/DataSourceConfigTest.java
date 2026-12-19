package org.asura.multi.datasource.transaction.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 两个配置类的纯单元测试。
 *
 * <p>这些断言防的都是"配置写错了启动不报错"的坑：
 * MySQL 管理器丢了 {@code @Primary}，不写 {@code transactionManager} 的 {@code @Transactional} 会直接启动失败；
 * 分页插件少了 {@code DbType.MYSQL} 会在运行期按方言猜；乐观锁插件没挂上，{@code @Version} 就形同虚设。
 */
class DataSourceConfigTest {

    @Test
    @DisplayName("MySQL 事务管理器包着传入的数据源")
    void dataSourceTransactionManagerWrapsDataSource() {
        HikariDataSource dataSource = mock(HikariDataSource.class);

        DataSourceTransactionManager manager = new DataSourceConfig().dataSourceTransactionManager(dataSource);

        assertThat(manager.getDataSource()).isSameAs(dataSource);
        assertThat((PlatformTransactionManager) manager).isNotNull();
    }

    @Test
    @DisplayName("Mongo 事务管理器包着 MongoDatabaseFactory")
    void mongoTransactionManagerWrapsFactory() {
        MongoDatabaseFactory factory = mock(MongoDatabaseFactory.class);

        MongoTransactionManager manager = new DataSourceConfig().mongoTransactionManager(factory);

        assertThat(manager.getDatabaseFactory()).isSameAs(factory);
    }

    @Test
    @DisplayName("分页插件按 MySQL 方言注册，乐观锁插件也挂上了")
    void mybatisPlusInterceptorHasPaginationAndOptimisticLocker() {
        MybatisPlusInterceptor interceptor = new MybatisPlusConfig().mybatisPlusInterceptor();

        assertThat(interceptor.getInterceptors()).hasSize(2);
        assertThat(interceptor.getInterceptors().get(0)).isInstanceOf(PaginationInnerInterceptor.class);
        assertThat(((PaginationInnerInterceptor) interceptor.getInterceptors().get(0)).getDbType())
                .isEqualTo(DbType.MYSQL);
        assertThat(interceptor.getInterceptors().get(1)).isInstanceOf(OptimisticLockerInnerInterceptor.class);
    }
}