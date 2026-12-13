package org.asura.mybatisplus.druid.multi.datasource.datasource;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 路由数据源：有当前库走当前库，没有走默认库（用户库）。
 */
class RoutingDataSourceTest {

    private final DataSource user = mock(DataSource.class);
    private final DataSource company = mock(DataSource.class);
    private final DataSource order = mock(DataSource.class);
    private final Connection userConnection = mock(Connection.class);
    private final Connection companyConnection = mock(Connection.class);
    private final Connection orderConnection = mock(Connection.class);

    private RoutingDataSource routing;

    @BeforeEach
    void setUp() throws SQLException {
        when(user.getConnection()).thenReturn(userConnection);
        when(company.getConnection()).thenReturn(companyConnection);
        when(order.getConnection()).thenReturn(orderConnection);

        routing = new RoutingDataSource();
        routing.setTargetDataSources(Map.of(
                Database.USER, user,
                Database.COMPANY, company,
                Database.ORDER, order));
        routing.setDefaultTargetDataSource(user);
        routing.setLenientFallback(false);
        routing.afterPropertiesSet();
    }

    @AfterEach
    void tearDown() {
        DataSourceContext.clear();
    }

    @Test
    @DisplayName("没有设置当前库时走默认库")
    void fallsBackToDefault() throws SQLException {
        assertThat(routing.getConnection()).isSameAs(userConnection);
    }

    @Test
    @DisplayName("压栈的库决定取哪条连接")
    void routesToCurrentDatabase() throws SQLException {
        DataSourceContext.push(Database.COMPANY);
        assertThat(routing.getConnection()).isSameAs(companyConnection);

        DataSourceContext.push(Database.ORDER);
        assertThat(routing.getConnection()).isSameAs(orderConnection);
    }

    @Test
    @DisplayName("lookup key 就是 Database 枚举本身")
    void lookupKeyIsDatabaseEnum() {
        DataSourceContext.push(Database.ORDER);

        assertThat(routing.determineCurrentLookupKey()).isEqualTo(Database.ORDER);
    }

}