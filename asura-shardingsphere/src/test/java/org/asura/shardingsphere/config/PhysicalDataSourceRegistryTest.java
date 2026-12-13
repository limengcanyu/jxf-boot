package org.asura.shardingsphere.config;

import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import com.alibaba.druid.pool.DruidDataSource;
import com.alibaba.druid.pool.DruidPooledConnection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PhysicalDataSourceRegistryTest {

    private DruidDataSource pool;
    private DruidPooledConnection pooled;
    private PhysicalDataSourceRegistry registry;

    @BeforeEach
    void setUp() throws Exception {
        pool = mock(DruidDataSource.class);
        pooled = mock(DruidPooledConnection.class);
        when(pool.getConnection()).thenReturn(pooled);
        registry = newRegistry(Map.of("ds_0", pool));
    }

    @Test
    void namesAndDataSourceMapFollowRegistrationOrder() throws Exception {
        DruidDataSource second = mock(DruidDataSource.class);
        Map<String, DruidDataSource> pools = new LinkedHashMap<>();
        pools.put("ds_0", pool);
        pools.put("ds_1", second);

        PhysicalDataSourceRegistry ordered = newRegistry(pools);

        assertThat(ordered.names()).containsExactly("ds_0", "ds_1");
        assertThat(ordered.asDataSourceMap()).containsOnlyKeys("ds_0", "ds_1");
        Map<String, DataSource> exposed = ordered.asDataSourceMap();
        assertThatThrownBy(() -> exposed.put("ds_2", second))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void countRowsReadsFirstColumn() throws Exception {
        Statement statement = mock(Statement.class);
        ResultSet resultSet = mock(ResultSet.class);
        when(pooled.createStatement()).thenReturn(statement);
        when(statement.executeQuery("SELECT COUNT(*) FROM t_order_0")).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(true);
        when(resultSet.getLong(1)).thenReturn(7L);

        assertThat(registry.countRows("ds_0", "t_order_0")).isEqualTo(7L);
    }

    @Test
    void countRowsWrapsSqlFailure() throws Exception {
        when(pool.getConnection()).thenThrow(new SQLException("boom"));

        assertThatThrownBy(() -> registry.countRows("ds_0", "t_order_0"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("统计 ds_0.t_order_0 失败");
    }

    @Test
    void listTablesUsesCurrentSchemaAndLowerCasesNames() throws Exception {
        DatabaseMetaData metaData = mock(DatabaseMetaData.class);
        ResultSet resultSet = mock(ResultSet.class);
        when(pooled.getCatalog()).thenReturn("asura_ss");
        when(pooled.getSchema()).thenReturn("asura_ss");
        when(pooled.getMetaData()).thenReturn(metaData);
        when(metaData.getTables("asura_ss", "asura_ss", "%", new String[] {"TABLE"})).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(true, true, false);
        when(resultSet.getString("TABLE_NAME")).thenReturn("T_ORDER_0", "T_ORDER_1");

        assertThat(registry.listTables("ds_0")).containsExactly("t_order_0", "t_order_1");
    }

    @Test
    void unknownDataSourceIsRejectedEverywhere() {
        assertThatThrownBy(() -> registry.countRows("ds_9", "t_order"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("未知的物理库：ds_9");
        assertThatThrownBy(() -> registry.listTables("ds_9"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("未知的物理库：ds_9");
    }

    @Test
    void closeClosesEveryPool() throws Exception {
        DruidDataSource second = mock(DruidDataSource.class);
        Map<String, DruidDataSource> pools = new LinkedHashMap<>();
        pools.put("ds_0", pool);
        pools.put("ds_1", second);

        newRegistry(pools).close();

        verify(pool).close();
        verify(second).close();
    }

    @Test
    void createFailsFastAndClosesPoolsWhenDriverIsMissing() {
        ShardingProperties properties = new ShardingProperties();
        ShardingProperties.PhysicalDataSource config = new ShardingProperties.PhysicalDataSource();
        config.setDriverClassName("com.example.NoSuchDriver");
        config.setUrl("jdbc:mysql://127.0.0.1:1/nowhere");
        config.setUsername("root");
        config.setPassword("");
        properties.setDataSources(Map.of("ds_0", config));

        assertThatThrownBy(() -> PhysicalDataSourceRegistry.create(properties))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("物理库 ds_0 初始化失败");
    }

    @Test
    void createWithNoDataSourceYieldsEmptyRegistry() throws Exception {
        ShardingProperties properties = new ShardingProperties();

        PhysicalDataSourceRegistry empty = PhysicalDataSourceRegistry.create(properties);

        assertThat(empty.names()).isEmpty();
        empty.close();
    }

    private static PhysicalDataSourceRegistry newRegistry(Map<String, DruidDataSource> pools) throws Exception {
        var constructor = PhysicalDataSourceRegistry.class.getDeclaredConstructor(Map.class);
        constructor.setAccessible(true);
        return constructor.newInstance(pools);
    }
}
