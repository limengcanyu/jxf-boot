package org.asura.batch.config;

import org.springframework.batch.core.repository.dao.JobExecutionDao;
import org.springframework.batch.core.repository.dao.jdbc.JdbcJobExecutionDao;
import org.springframework.batch.core.repository.dao.jdbc.JdbcJobInstanceDao;
import org.springframework.batch.core.repository.explore.support.JdbcJobExplorerFactoryBean;

/**
 * 修补 {@link JdbcJobExplorerFactoryBean}：它装出来的 {@code JdbcJobExecutionDao} 没有注入
 * {@code jobInstanceDao}，结果 {@code getJobExecution(id)} 一路 NPE——
 * "列表能查（走 findJobExecutions），单条查就 500"。
 *
 * <p>父类的 {@code createJobExecutionDao()} 是 protected 的扩展点，这里拿到 DAO 后把实例 DAO 补上。
 * Spring Batch 6.1.0 的这个遗漏若不是缺陷，至少也不该由使用方去猜，所以把原因写在类注释里。
 */
public class BatchJobExplorerFactoryBean extends JdbcJobExplorerFactoryBean {

    @Override
    protected JobExecutionDao createJobExecutionDao() {
        JobExecutionDao jobExecutionDao = super.createJobExecutionDao();
        if (jobExecutionDao instanceof JdbcJobExecutionDao jdbcJobExecutionDao) {
            try {
                jdbcJobExecutionDao.setJobInstanceDao((JdbcJobInstanceDao) createJobInstanceDao());
            } catch (Exception ex) {
                throw new IllegalStateException("装配 JobExplorer 的 JobInstanceDao 失败", ex);
            }
        }
        return jobExecutionDao;
    }
}
