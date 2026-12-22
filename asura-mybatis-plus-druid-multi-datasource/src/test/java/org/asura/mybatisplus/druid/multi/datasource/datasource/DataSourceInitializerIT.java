package org.asura.mybatisplus.druid.multi.datasource.datasource;

import org.asura.mybatisplus.druid.multi.datasource.testsupport.AbstractMultiDataSourceIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationArguments;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * 建表脚本逐库执行：三个库各有自己的表，重复启动可重入（脚本里先 DROP）。
 *
 * <p>跑真实 MySQL 而不是 mock {@code DataSource}：`AUTO_INCREMENT`、中文种子数据、
 * 唯一键这些只有真执行一次才暴露；H2 的 MySQL 兼容模式恰好会替这些差异打掩护。
 *
 * <p>名字是 {@code *IT} 而不是 {@code *Test}：它依赖 Docker 里的数据库，
 * 按仓库约定不能混进 `mvn test`。
 */
class DataSourceInitializerIT extends AbstractMultiDataSourceIT {

    private static DataSource dataSource(String url) {
        return new DriverManagerDataSource(url, username(), password());
    }

    @Test
    @DisplayName("run 之后每个库都有自己的表和种子数据")
    void initializesEveryDatabase() {
        DataSource user = dataSource(userUrl());
        DataSource company = dataSource(companyUrl());
        DataSource order = dataSource(orderUrl());

        new DataSourceInitializer(user, company, order).run(mock(ApplicationArguments.class));

        assertThat(new JdbcTemplate(user).queryForObject("select count(*) from t_user", Integer.class))
                .isEqualTo(3);
        assertThat(new JdbcTemplate(company).queryForObject("select count(*) from t_company", Integer.class))
                .isEqualTo(2);
        assertThat(new JdbcTemplate(order).queryForObject("select count(*) from t_order_item", Integer.class))
                .isEqualTo(2);
    }

    @Test
    @DisplayName("公司库里没有用户表：三个库真的是三个独立 server，不是同一个库换前缀")
    void databasesAreIsolated() {
        new DataSourceInitializer(dataSource(userUrl()), dataSource(companyUrl()), dataSource(orderUrl()))
                .run(mock(ApplicationArguments.class));

        assertThatThrownBy(() -> new JdbcTemplate(dataSource(companyUrl()))
                .queryForObject("select count(*) from t_user", Integer.class))
                .isInstanceOf(BadSqlGrammarException.class);
    }

    @Test
    @DisplayName("重复执行不会因为表已存在而失败，订单行也不会翻倍（靠唯一键去重）")
    void isIdempotent() {
        DataSource user = dataSource(userUrl());
        DataSource company = dataSource(companyUrl());
        DataSource order = dataSource(orderUrl());
        DataSourceInitializer initializer = new DataSourceInitializer(user, company, order, true);

        initializer.run(mock(ApplicationArguments.class));
        initializer.run(mock(ApplicationArguments.class));

        assertThat(new JdbcTemplate(user).queryForObject("select count(*) from t_user", Integer.class))
                .isEqualTo(3);
        // 订单行原来没有唯一键：INSERT IGNORE 拦不住，第二次执行会变成 4 行
        assertThat(new JdbcTemplate(order).queryForObject("select count(*) from t_order_item", Integer.class))
                .isEqualTo(2);
    }

    @Test
    @DisplayName("默认不清库：已有业务数据在重启后必须还在")
    void keepsExistingDataByDefault() {
        DataSource user = dataSource(userUrl());
        DataSource company = dataSource(companyUrl());
        DataSource order = dataSource(orderUrl());
        new DataSourceInitializer(user, company, order, true).run(mock(ApplicationArguments.class));

        JdbcTemplate orderTemplate = new JdbcTemplate(order);
        orderTemplate.update("insert into t_order (order_no, user_id, company_id, amount, status, created_at, version) "
                + "values ('SO-SURVIVE-1', 1, 1, 1.00, 'CREATED', CURRENT_TIMESTAMP, 0)");

        // 模拟一次普通重启（reset-on-startup 关着）
        new DataSourceInitializer(user, company, order).run(mock(ApplicationArguments.class));

        // 改前脚本写死 DROP TABLE：这一行会消失，订单号从列表里静默不见
        assertThat(orderTemplate.queryForObject(
                "select count(*) from t_order where order_no = 'SO-SURVIVE-1'", Integer.class)).isEqualTo(1);
    }
}
