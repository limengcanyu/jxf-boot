package org.asura.mybatisplus.sharding.jdbc.config;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.sql.DataSource;

import com.alibaba.druid.pool.DruidDataSource;
import com.alibaba.druid.pool.DruidPooledConnection;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 物理库注册表：建池失败的防御分支 + 数行数/关池的 JDBC 交互。
 *
 * <p>正常建池与建表要真库，交给 {@code *IT}；这里用 mock 的 Druid 连接验证代码路径本身。
 */
class PhysicalDataSourceRegistryTest {

    @Test
    void createFailsFastWithTheOffendingDataSourceName() {
        ShardingProperties.PhysicalDataSource ds = new ShardingProperties.PhysicalDataSource();
        // 用不存在的驱动：Druid 的 init() 会立刻抛 SQLException，不产生重连线程也不会等超时
        ds.setUrl("jdbc:mysql://127.0.0.1:3306/asura_shard_0");
        ds.setDriverClassName("com.example.NotADriver");
        ds.setUsername("root");
        ds.setPassword("nope");
        ds.setInitialSize(0);
        ShardingProperties properties = new ShardingProperties();
        properties.setDataSources(Map.of("ds_0", ds));

        assertThatThrownBy(() -> PhysicalDataSourceRegistry.create(properties))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ds_0")
                .hasMessageContaining("初始化失败");
    }

    @Test
    void unknownDataSourceNameIsRejectedBeforeTouchingJdbc() throws Exception {
        PhysicalDataSourceRegistry registry = registryWith(new LinkedHashMap<>());

        assertThatThrownBy(() -> registry.countRows("ds_9", "t_order_0"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ds_9");
        assertThat(registry.names()).isEmpty();
        assertThat(registry.asDataSourceMap()).isEmpty();
    }

    @Test
    void countRowsReadsTheFirstColumnOfThePhysicalTable() throws Exception {
        DruidDataSource ds = mock(DruidDataSource.class);
        DruidPooledConnection connection = mock(DruidPooledConnection.class);
        Statement statement = mock(Statement.class);
        ResultSet resultSet = mock(ResultSet.class);
        when(ds.getConnection()).thenReturn(connection);
        when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery("SELECT COUNT(*) FROM t_order_1")).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(true);
        when(resultSet.getLong(1)).thenReturn(9L);
        Map<String, DruidDataSource> pools = new LinkedHashMap<>();
        pools.put("ds_0", ds);
        PhysicalDataSourceRegistry registry = registryWith(pools);

        assertThat(registry.countRows("ds_0", "t_order_1")).isEqualTo(9L);
        assertThat(registry.names()).containsExactly("ds_0");
        assertThat(registry.asDataSourceMap()).containsOnlyKeys("ds_0");
        verify(resultSet).close();
    }

    @Test
    void countRowsWrapsJdbcFailuresWithContext() throws Exception {
        DruidDataSource ds = mock(DruidDataSource.class);
        when(ds.getConnection()).thenThrow(new SQLException("连接断了"));
        Map<String, DruidDataSource> pools = new LinkedHashMap<>();
        pools.put("ds_0", ds);

        assertThatThrownBy(() -> registryWith(pools).countRows("ds_0", "t_order_0"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ds_0.t_order_0");
    }

    @Test
    void closeClosesEveryPool() throws Exception {
        DruidDataSource ds0 = mock(DruidDataSource.class);
        DruidDataSource ds1 = mock(DruidDataSource.class);
        Map<String, DruidDataSource> pools = new LinkedHashMap<>();
        pools.put("ds_0", ds0);
        pools.put("ds_1", ds1);

        registryWith(pools).close();

        verify(ds0).close();
        verify(ds1).close();
    }

    @Test
    void initSchemaReportsWhichDataSourceFailed() throws Exception {
        DataSource broken = mock(DataSource.class);
        when(broken.getConnection()).thenThrow(new SQLException("库不存在"));
        Method initSchema = PhysicalDataSourceRegistry.class
                .getDeclaredMethod("initSchema", String.class, DataSource.class, String.class);
        initSchema.setAccessible(true);

        assertThatThrownBy(() -> initSchema.invoke(null, "ds_1", broken, "db/schema.sql"))
                .isInstanceOf(InvocationTargetException.class)
                .cause()
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ds_1")
                .hasMessageContaining("建表脚本失败");
    }

    /**
     * 绕过静态工厂直接造实例：正常路径要连真库，这里只验防御分支与 JDBC 交互。
     */
    private static PhysicalDataSourceRegistry registryWith(Map<String, DruidDataSource> pools) throws Exception {
        Constructor<PhysicalDataSourceRegistry> constructor =
                PhysicalDataSourceRegistry.class.getDeclaredConstructor(Map.class);
        constructor.setAccessible(true);
        return constructor.newInstance(pools);
    }
}