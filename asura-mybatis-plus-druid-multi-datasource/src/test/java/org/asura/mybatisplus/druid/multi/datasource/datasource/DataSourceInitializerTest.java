package org.asura.mybatisplus.druid.multi.datasource.datasource;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationArguments;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 建表脚本逐库执行：三个库各有自己的表，重复启动可重入（脚本里先 DROP）。
 *
 * <p>用真实 H2 而不是 mock {@code DataSource}：脚本写错、表名写错这类问题
 * 只有真执行一次才暴露。
 */
class DataSourceInitializerTest {

    private static JdbcDataSource h2(String name) {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + name + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        return dataSource;
    }

    @Test
    @DisplayName("run 之后每个库都有自己的表和种子数据")
    void initializesEveryDatabase() {
        JdbcDataSource user = h2("init_user");
        JdbcDataSource company = h2("init_company");
        JdbcDataSource order = h2("init_order");

        new DataSourceInitializer(user, company, order).run(mock(ApplicationArguments.class));

        assertThat(new JdbcTemplate(user).queryForObject("select count(*) from t_user", Integer.class))
                .isEqualTo(3);
        assertThat(new JdbcTemplate(company).queryForObject("select count(*) from t_company", Integer.class))
                .isEqualTo(2);
        assertThat(new JdbcTemplate(order).queryForObject("select count(*) from t_order_item", Integer.class))
                .isEqualTo(2);
    }

    @Test
    @DisplayName("重复执行不会因为表已存在而失败（脚本自带 DROP）")
    void isIdempotent() {
        JdbcDataSource user = h2("init_user_again");
        JdbcDataSource company = h2("init_company_again");
        JdbcDataSource order = h2("init_order_again");
        DataSourceInitializer initializer = new DataSourceInitializer(user, company, order);

        initializer.run(mock(ApplicationArguments.class));
        initializer.run(mock(ApplicationArguments.class));

        assertThat(new JdbcTemplate(user).queryForObject("select count(*) from t_user", Integer.class))
                .isEqualTo(3);
    }

}