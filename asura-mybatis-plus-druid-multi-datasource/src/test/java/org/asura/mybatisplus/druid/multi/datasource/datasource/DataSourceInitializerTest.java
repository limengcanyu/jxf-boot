package org.asura.mybatisplus.druid.multi.datasource.datasource;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationArguments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 逐库跑建表脚本：用 mock 的 {@link DataSource} 抓住真正下发的 SQL，
 * 不需要数据库就能验证“三个库各跑自己那份脚本”。
 *
 * <p>脚本能不能在真库上落地由 {@code DataSourceInitializerIT} 负责。
 */
class DataSourceInitializerTest {

    private record Recorder(DataSource dataSource, List<String> sqls) {
    }

    private static Recorder recorder() {
        List<String> sqls = new ArrayList<>();
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        Statement statement = mock(Statement.class);
        try {
            when(dataSource.getConnection()).thenReturn(connection);
            when(connection.getAutoCommit()).thenReturn(true);
            when(connection.createStatement()).thenReturn(statement);
            // ScriptUtils 用 getMoreResults()/getUpdateCount() 判断是否还有结果集，默认值会死循环
            when(statement.getMoreResults()).thenReturn(false);
            when(statement.getUpdateCount()).thenReturn(-1);
            when(statement.execute(anyString())).thenAnswer(invocation -> {
                sqls.add(invocation.getArgument(0));
                return false;
            });
        }
        catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return new Recorder(dataSource, sqls);
    }

    @Test
    @DisplayName("run 依次初始化用户库、公司库、订单库，各自执行自己的脚本")
    void runsEveryDatabaseScript() throws Exception {
        Recorder user = recorder();
        Recorder company = recorder();
        Recorder order = recorder();

        new DataSourceInitializer(user.dataSource(), company.dataSource(), order.dataSource())
                .run(mock(ApplicationArguments.class));

        assertThat(user.sqls()).anyMatch(sql -> sql.contains("t_user"));
        // 默认不清库：一条 drop 都不能有
        assertThat(user.sqls()).noneMatch(sql -> sql.toLowerCase().contains("drop table"));
        assertThat(company.sqls()).noneMatch(sql -> sql.toLowerCase().contains("drop table"));
        assertThat(order.sqls()).noneMatch(sql -> sql.toLowerCase().contains("drop table"));
        assertThat(user.sqls()).noneMatch(sql -> sql.contains("t_company") || sql.contains("t_order_item"));
        assertThat(company.sqls()).anyMatch(sql -> sql.contains("t_company"));
        assertThat(company.sqls()).noneMatch(sql -> sql.contains("t_user"));
        assertThat(order.sqls()).anyMatch(sql -> sql.contains("t_order_item"));
        assertThat(order.sqls()).noneMatch(sql -> sql.contains("t_user"));

        verify(user.dataSource()).getConnection();
        verify(company.dataSource()).getConnection();
        verify(order.dataSource()).getConnection();
    }

    @Test
    @DisplayName("某个库连不上时抛异常，不会伪装成初始化成功")
    void failsWhenDatabaseIsUnreachable() throws Exception {
        Recorder broken = recorder();
        when(broken.dataSource().getConnection()).thenThrow(new java.sql.SQLException("boom"));

        DataSourceInitializer initializer =
                new DataSourceInitializer(broken.dataSource(), recorder().dataSource(), recorder().dataSource());

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> initializer.run(mock(ApplicationArguments.class)))
                .hasStackTraceContaining("boom");
    }
    @Test
    @DisplayName("resetOnStartup=true 时先按 Database.tables() 的顺序 DROP，再跑脚本")
    void resetDropsTablesBeforeScript() throws Exception {
        Recorder order = recorder();
        new DataSourceInitializer(recorder().dataSource(), recorder().dataSource(),
                order.dataSource(), true)
                .run(mock(ApplicationArguments.class));

        // 子表在前：将来加外键时不会因为"父表已 drop、子表还在"失败。
        // DROP 用全等匹配：t_order_item 的前缀也是 t_order，startsWith 会把它俩混成一条
        int itemDrop = indexOfExact(order.sqls(), "drop table if exists t_order_item");
        int orderDrop = indexOfExact(order.sqls(), "drop table if exists t_order");
        int create = indexOfContaining(order.sqls(), "create table if not exists t_order (");
        assertThat(itemDrop).isGreaterThanOrEqualTo(0);
        assertThat(orderDrop).isGreaterThan(itemDrop);
        assertThat(create).isGreaterThan(orderDrop);
    }

    private static int indexOfExact(List<String> sqls, String sql) {
        for (int i = 0; i < sqls.size(); i++) {
            if (sqls.get(i).trim().equalsIgnoreCase(sql)) {
                return i;
            }
        }
        return -1;
    }

    private static int indexOfContaining(List<String> sqls, String fragment) {
        for (int i = 0; i < sqls.size(); i++) {
            if (sqls.get(i).toLowerCase().contains(fragment)) {
                return i;
            }
        }
        return -1;
    }

    @Test
    @DisplayName("重置模式下连不上库：抛异常并带上库名，不假装清理成功")
    void failsWhenDropCannotConnect() throws Exception {
        DataSource broken = mock(DataSource.class);
        when(broken.getConnection()).thenThrow(new SQLException("unreachable", "08001"));
        Recorder company = recorder();
        Recorder order = recorder();

        assertThatThrownBy(() -> new DataSourceInitializer(broken, company.dataSource(), order.dataSource(), true)
                .run(mock(ApplicationArguments.class)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("用户库");
    }

}
