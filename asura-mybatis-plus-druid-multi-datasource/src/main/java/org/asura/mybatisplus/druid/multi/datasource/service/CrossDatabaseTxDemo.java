package org.asura.mybatisplus.druid.multi.datasource.service;

import org.asura.mybatisplus.druid.multi.datasource.datasource.Database;
import org.asura.mybatisplus.druid.multi.datasource.datasource.DataSourceContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 反面样例：在一个 {@code @Transactional} 里切库。
 *
 * <p>方法一进来事务就向路由数据源取了连接（默认库=用户库）并绑定到线程上，
 * 后面再 {@link DataSourceContext#runWith} 切到订单库，MyBatis/JdbcTemplate 走的仍是
 * 已绑定的那条用户库连接，于是 SQL 打到用户库上——表不存在，直接报错。
 *
 * <p>这个类只被 {@code CrossDatabaseTransactionIT} 调用，用来把“事务内切库无效”变成可断言的测试。
 */
@Service
public class CrossDatabaseTxDemo {

    private final JdbcTemplate jdbcTemplate;

    public CrossDatabaseTxDemo(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 先往用户库写一行，再“切到订单库”写一行，最后抛异常。
     *
     * <p>期望：第二条 SQL 在用户库上执行，抛“表不存在”；事务回滚，第一条写入也不留下。
     */
    @Transactional
    public void writeUserThenOrderAndFail(String username) {
        jdbcTemplate.update("insert into t_user (username, display_name, order_count, created_at) "
                + "values (?, ?, 0, CURRENT_TIMESTAMP)", username, "切库演示");

        DataSourceContext.runWith(Database.ORDER, () -> jdbcTemplate.update(
                "insert into t_order (order_no, user_id, company_id, amount, status, created_at, version) "
                        + "values (?, 1, 1, 0.00, 'CREATED', CURRENT_TIMESTAMP, 0)", "DEMO-" + username));

        throw new IllegalStateException("演示：事务内切库无效");
    }
}
