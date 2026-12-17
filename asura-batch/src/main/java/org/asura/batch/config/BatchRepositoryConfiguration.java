package org.asura.batch.config;

import javax.sql.DataSource;

import org.springframework.batch.core.configuration.support.DefaultBatchConfiguration;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.repository.explore.JobExplorer;
import org.springframework.batch.core.repository.support.JdbcJobRepositoryFactoryBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * 把 JobRepository / JobExplorer 接到真实数据库。
 *
 * <p>Boot 4 的 {@code spring-boot-batch} 不再提供 {@code spring.batch.jdbc.initialize-schema} 这类配置项，
 * 默认装出来的仓库是 {@code ResourcelessJobRepository}——执行记录只存在内存里：
 * 重启即丢，而且每次执行的 id 都从 1 开始（本模块第一版就是这个现象，以为 id 写错了，实际是仓库没落库）。
 *
 * <p>这里继承 {@link DefaultBatchConfiguration} 并重写 {@code jobRepository()}，Boot 的
 * {@code BatchAutoConfiguration} 因为"容器里已有 DefaultBatchConfiguration"而自动让位。
 * 元数据表由 {@code spring.sql.init} 执行 {@code db/schema.sql} + {@code db/batch-schema.sql} 建立。
 *
 * <p>{@code setDatabaseType} 必须和数据源方言一致。早先接 HSQLDB 时写的是 {@code "HSQL"}，
 * 换到 MySQL 后忘了改，症状是每次启动 job 都报
 * {@code Column count doesn't match value count at row 1}——
 * {@code BATCH_*_SEQ} 表的取号语句是按方言拼的，方言错了拼出来的 SQL 列数对不上。
 */
@Configuration
public class BatchRepositoryConfiguration extends DefaultBatchConfiguration {

    private final DataSource dataSource;

    private final PlatformTransactionManager transactionManager;

    public BatchRepositoryConfiguration(DataSource dataSource, PlatformTransactionManager transactionManager) {
        this.dataSource = dataSource;
        this.transactionManager = transactionManager;
    }

    @Override
    protected PlatformTransactionManager getTransactionManager() {
        return transactionManager;
    }

    /**
     * 这里的 try/catch 不是"防御性编程"，是签名逼出来的：父类
     * {@code DefaultBatchConfiguration.jobRepository()} 没有声明 {@code throws}，
     * 而 {@code afterPropertiesSet()} 抛受检异常，只能在这里就地包装。
     * 这两行只在初始化失败时执行（正常启动永远进不去），别为了覆盖率去伪造一个坏数据源。
     */
    @Override
    @Bean
    public JobRepository jobRepository() {
        JdbcJobRepositoryFactoryBean factory = new JdbcJobRepositoryFactoryBean();
        factory.setDataSource(dataSource);
        factory.setTransactionManager(transactionManager);
        factory.setDatabaseType("MYSQL");
        try {
            factory.afterPropertiesSet();
            return factory.getObject();
        } catch (Exception exception) {
            throw new IllegalStateException("初始化 JobRepository 失败", exception);
        }
    }

    /**
     * 查询执行历史要用 JDBC 版 JobExplorer，且标 {@code @Primary}：
     * 容器里还有 Spring Batch 自己装的那个（走 ResourcelessJobRepository），不指定主候选会注入歧义。
     */
    @Bean
    @Primary
    public JobExplorer batchJobExplorer() throws Exception {
        BatchJobExplorerFactoryBean factory = new BatchJobExplorerFactoryBean();
        factory.setDataSource(dataSource);
        factory.setTransactionManager(transactionManager);
        factory.afterPropertiesSet();
        return factory.getObject();
    }
}
