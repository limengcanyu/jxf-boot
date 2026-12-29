package org.asura.batch.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.lang.reflect.Field;

import javax.sql.DataSource;

import org.springframework.transaction.PlatformTransactionManager;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.repository.dao.JobExecutionDao;
import org.springframework.batch.core.repository.dao.jdbc.JdbcJobExecutionDao;

/**
 * {@link BatchJobExplorerFactoryBean} 这个"补丁"到底补没补上。
 *
 * <p>父类 {@code JdbcJobExplorerFactoryBean} 装出来的 {@code JdbcJobExecutionDao} 没注入
 * {@code jobInstanceDao}，症状是"执行列表能查、单条查就 NPE"——只跑 IT 时表现为一个 500，
 * 很难一眼看出是缺了这一行。这里把 protected 扩展点暴露出来，直接断言 DAO 里那个字段非空。
 */
class BatchJobExplorerFactoryBeanTest {

    @Test
    @DisplayName("createJobExecutionDao 返回的 DAO 必须已经注入 jobInstanceDao")
    void injectsJobInstanceDao() throws Exception {
        ExposedFactoryBean factoryBean = new ExposedFactoryBean();
        // 父类的 createJobExecutionDao() 用的是 afterPropertiesSet() 里建好的 JdbcTemplate，
        // 所以先走一遍初始化（数据源用 mock，不连库）
        factoryBean.setDataSource(mock(DataSource.class));
        factoryBean.setTransactionManager(mock(PlatformTransactionManager.class));
        factoryBean.afterPropertiesSet();
        JobExecutionDao dao = factoryBean.exposeCreateJobExecutionDao();

        assertThat(dao).isNotNull();
        assertThat(readJobInstanceDao(dao)).as("没注入的话 getJobExecution(id) 会 NPE").isNotNull();
    }

    @Test
    @DisplayName("JobInstanceDao 建不出来时转成带说明的 IllegalStateException，不把受检异常漏出去")
    void wrapsInstanceDaoFailure() {
        BrokenInstanceDaoFactoryBean factoryBean = new BrokenInstanceDaoFactoryBean();
        // 不走 afterPropertiesSet()：它自己会先建一遍 DAO。这里只补上 createJobExecutionDao() 要用的 JDBC 操作
        factoryBean.setJdbcOperations(mock(org.springframework.jdbc.core.JdbcOperations.class));

        org.assertj.core.api.Assertions.assertThatThrownBy(factoryBean::exposeCreateJobExecutionDao)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("装配 JobExplorer 的 JobInstanceDao 失败")
                .hasRootCauseMessage("instance dao 建不出来");
    }

    private static Object readJobInstanceDao(JobExecutionDao dao) throws Exception {
        Field field = JdbcJobExecutionDao.class.getDeclaredField("jobInstanceDao");
        field.setAccessible(true);
        return field.get(dao);
    }

    /** 只为了把 protected 的扩展点暴露给测试，不改变任何行为。 */
    private static final class ExposedFactoryBean extends BatchJobExplorerFactoryBean {

        JobExecutionDao exposeCreateJobExecutionDao() {
            return createJobExecutionDao();
        }
    }

    /** 实例 DAO 建不出来（缺表/缺权限/驱动不认），用来验证兜底那两行。 */
    private static final class BrokenInstanceDaoFactoryBean extends BatchJobExplorerFactoryBean {

        JobExecutionDao exposeCreateJobExecutionDao() {
            return createJobExecutionDao();
        }

        @Override
        protected org.springframework.batch.core.repository.dao.JobInstanceDao createJobInstanceDao() {
            throw new IllegalStateException("instance dao 建不出来");
        }
    }
}