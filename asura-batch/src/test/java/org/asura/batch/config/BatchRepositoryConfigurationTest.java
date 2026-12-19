package org.asura.batch.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * 没配数据源时的启动行为。
 *
 * <p>这两条不是为了凑覆盖率，而是钉住"失败得早、失败得清楚"：漏配 {@code DataSource} 时
 * 必须在装配仓库的那一步就抛出带上下文的异常，而不是等第一个 job 启动时抛一个
 * 与配置毫无关系的 SQL 错误。
 */
class BatchRepositoryConfigurationTest {

    @Test
    @DisplayName("缺 DataSource → 装配 JobRepository 时立即失败，并说明是这一步")
    void jobRepositoryFailsFastWithoutDataSource() {
        BatchRepositoryConfiguration configuration = new BatchRepositoryConfiguration(
                null, mock(org.springframework.transaction.PlatformTransactionManager.class));

        assertThatThrownBy(configuration::jobRepository)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("初始化 JobRepository 失败");
    }

    @Test
    @DisplayName("缺 DataSource → 装配 JobExplorer 时立即失败")
    void jobExplorerFailsFastWithoutDataSource() {
        BatchRepositoryConfiguration configuration = new BatchRepositoryConfiguration(
                null, mock(org.springframework.transaction.PlatformTransactionManager.class));

        // 失败点在父类的 afterPropertiesSet（DataSource 断言），还轮不到子类补 JobInstanceDao
        assertThatThrownBy(configuration::batchJobExplorer)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DataSource must not be null");
    }
}