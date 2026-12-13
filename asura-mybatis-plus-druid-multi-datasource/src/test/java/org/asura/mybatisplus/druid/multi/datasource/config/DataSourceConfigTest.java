package org.asura.mybatisplus.druid.multi.datasource.config;

import java.sql.Connection;
import java.sql.SQLException;

import javax.sql.DataSource;

import com.alibaba.druid.pool.DruidDataSource;

import org.asura.mybatisplus.druid.multi.datasource.datasource.Database;
import org.asura.mybatisplus.druid.multi.datasource.datasource.DataSourceContext;
import org.asura.mybatisplus.druid.multi.datasource.datasource.RoutingDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 装配：三个物理池都是 Druid，路由数据源打 {@code @Primary} 且默认落用户库。
 */
class DataSourceConfigTest {

    private final DataSourceConfig config = new DataSourceConfig();

    @AfterEach
    void tearDown() {
        DataSourceContext.clear();
    }

    @Test
    @DisplayName("三个物理数据源都是 DruidDataSource（@ConfigurationProperties 绑定到它上面）")
    void physicalDataSourcesAreDruid() {
        assertThat(config.userDataSource()).isInstanceOf(DruidDataSource.class);
        assertThat(config.companyDataSource()).isInstanceOf(DruidDataSource.class);
        assertThat(config.orderDataSource()).isInstanceOf(DruidDataSource.class);
    }

    @Test
    @DisplayName("路由数据源按当前库选连接，没有当前库时用用户库")
    void routingDataSourceWiresThreeTargets() throws SQLException {
        DataSource user = mock(DataSource.class);
        DataSource company = mock(DataSource.class);
        DataSource order = mock(DataSource.class);
        Connection userConnection = mock(Connection.class);
        Connection orderConnection = mock(Connection.class);
        when(user.getConnection()).thenReturn(userConnection);
        when(order.getConnection()).thenReturn(orderConnection);

        DataSource dataSource = config.dataSource(user, company, order);

        assertThat(dataSource).isInstanceOf(RoutingDataSource.class);
        RoutingDataSource routing = (RoutingDataSource) dataSource;
        routing.afterPropertiesSet();

        assertThat(routing.getConnection()).isSameAs(userConnection);

        DataSourceContext.push(Database.ORDER);
        assertThat(routing.getConnection()).isSameAs(orderConnection);
    }

}