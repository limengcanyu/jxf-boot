package org.asura.shardingsphere.config;

import java.sql.Connection;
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
import static org.mockito.ArgumentMatchers.anyString;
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

    @Test
    void buildConfiguresPoolAndDoesNotEagerlyConnect() throws Exception {
        ShardingProperties.PhysicalDataSource config = new ShardingProperties.PhysicalDataSource();
        config.setDriverClassName("com.mysql.cj.jdbc.Driver");
        config.setUrl("jdbc:mysql://127.0.0.1:1/never_connected");
        config.setUsername("shard_user");
        config.setPassword("shard_pwd");
        // initialSize=0、minIdle=0 时 Druid 只校验参数、不建连接，所以这个用例不需要库
        config.setInitialSize(0);
        config.setMinIdle(0);
        config.setMaxActive(7);

        DruidDataSource built = PhysicalDataSourceRegistry.build("ds_0", config);
        try {
            assertThat(built.getName()).isEqualTo("ds_0");
            // 逐个回读：漏设任何一项（尤其账号密码）都会在真连库时才炸，那时已经分不清是哪片库
            assertThat(built.getDriverClassName()).isEqualTo("com.mysql.cj.jdbc.Driver");
            assertThat(built.getUrl()).isEqualTo("jdbc:mysql://127.0.0.1:1/never_connected");
            assertThat(built.getUsername()).isEqualTo("shard_user");
            assertThat(built.getPassword()).isEqualTo("shard_pwd");
            assertThat(built.getMaxActive()).isEqualTo(7);
            assertThat(built.getValidationQuery()).isEqualTo("SELECT 1");
        } finally {
            built.close();
        }
    }

    @Test
    void buildWrapsDriverFailureWithPoolNameAndUrl() {
        ShardingProperties.PhysicalDataSource config = new ShardingProperties.PhysicalDataSource();
        config.setDriverClassName("com.example.NoSuchDriver");
        config.setUrl("jdbc:nowhere://x");

        assertThatThrownBy(() -> PhysicalDataSourceRegistry.build("ds_9", config))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ds_9")
                .hasMessageContaining("jdbc:nowhere://x");
    }

    @Test
    void createInitializesEveryPhysicalDatabase() throws Exception {
        DruidDataSource ds0 = scriptedPool();
        DruidDataSource ds1 = scriptedPool();
        Map<String, DruidDataSource> pools = new LinkedHashMap<>();
        pools.put("ds_0", ds0);
        pools.put("ds_1", ds1);

        PhysicalDataSourceRegistry created = PhysicalDataSourceRegistry.create(twoDataSources(pools.keySet()),
                (name, config) -> pools.get(name));

        assertThat(created.names()).containsExactly("ds_0", "ds_1");
        // 两个库都执行过建表脚本（各自的连接被取一次）
        verify(ds0).getConnection();
        verify(ds1).getConnection();
        created.close();
    }

    @Test
    void createClosesBuiltPoolsWhenOneSchemaFails() throws Exception {
        DruidDataSource healthy = scriptedPool();
        DruidDataSource broken = mock(DruidDataSource.class);
        when(broken.getConnection()).thenThrow(new SQLException("连不上"));
        Map<String, DruidDataSource> pools = new LinkedHashMap<>();
        pools.put("ds_0", healthy);
        pools.put("ds_1", broken);

        // 建表失败必须回滚：只把异常抛出去会留下半开的池，进程重启前一直占着 MySQL 连接
        assertThatThrownBy(() -> PhysicalDataSourceRegistry.create(twoDataSources(pools.keySet()),
                (name, config) -> pools.get(name)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ds_1");

        verify(healthy).close();
        verify(broken).close();
    }

    @Test
    void initSchemaPrefersThePerDatabaseScriptWhenItExists() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        when(dataSource.getConnection()).thenThrow(new SQLException("连不上"));

        // 分库规格里 schema-ds_1.sql 存在：脚本路径必须落在它身上，而不是共享脚本
        assertThatThrownBy(() -> PhysicalDataSourceRegistry.initSchema("ds_1", dataSource,
                "sharding/sharding-databases/schema.sql"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("schema-ds_1.sql");
    }

    @Test
    void initSchemaFallsBackToTheSharedScriptWhenNoPerDatabaseOne() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        when(dataSource.getConnection()).thenThrow(new SQLException("连不上"));

        assertThatThrownBy(() -> PhysicalDataSourceRegistry.initSchema("ds_9", dataSource,
                "sharding/sharding-databases/schema.sql"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("schema.sql")
                .hasMessageNotContaining("ds_9.sql");
    }

    @Test
    void initSchemaToleratesSchemaLocationsWithoutSqlSuffix() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        when(dataSource.getConnection()).thenThrow(new SQLException("连不上"));

        // 配置里写了个没有 .sql 后缀的路径：不能把库名拼到最后一个字符后面就完事
        assertThatThrownBy(() -> PhysicalDataSourceRegistry.initSchema("ds_0", dataSource, "db/schema"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("db/schema");
    }

    @Test
    void initSchemaWrapsBadDdlAsRuntimeExceptionWithScriptPath() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        Statement statement = mock(Statement.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.createStatement()).thenReturn(statement);
        // DDL 写错时 ScriptUtils 抛的是 ScriptException（RuntimeException），
        // 只 catch SQLException 的话启动日志里就只剩一句语法错，看不出是哪个库
        when(statement.execute(anyString())).thenThrow(new IllegalStateException("You have an error in your SQL syntax"));

        assertThatThrownBy(() -> PhysicalDataSourceRegistry.initSchema("ds_0", dataSource,
                "sharding/sharding-tables/schema.sql"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ds_0")
                .hasMessageContaining("sharding/sharding-tables/schema.sql");
    }

    @Test
    void listTablesWrapsSqlFailure() throws Exception {
        when(pool.getConnection()).thenThrow(new SQLException("boom"));

        assertThatThrownBy(() -> registry.listTables("ds_0"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("列出 ds_0 的表失败");
    }

    @Test
    void countRowsRejectsIdentifiersThatAreNotPlainTableNames() {
        // 表名只能拼进 SQL（标识符没有占位符），所以必须在入口挡住半句 SQL
        for (String illegal : new String[] {null, "t_order; DROP TABLE t_order", "t_order_0 --", " "}) {
            assertThatThrownBy(() -> registry.countRows("ds_0", illegal))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("非法表名");
        }
    }

    private static DruidDataSource scriptedPool() throws Exception {
        DruidDataSource pool = mock(DruidDataSource.class);
        // DruidDataSource#getConnection() 的返回类型是 DruidPooledConnection（协变），
        // 用 java.sql.Connection 打桩会编译不过
        DruidPooledConnection connection = mock(DruidPooledConnection.class);
        Statement statement = mock(Statement.class);
        when(pool.getConnection()).thenReturn(connection);
        when(connection.createStatement()).thenReturn(statement);
        // ScriptUtils 用 getMoreResults()/getUpdateCount() 判断还有没有结果集，默认值会死循环
        when(statement.getMoreResults()).thenReturn(false);
        when(statement.getUpdateCount()).thenReturn(-1);
        return pool;
    }

    private static ShardingProperties twoDataSources(java.util.Set<String> names) {
        ShardingProperties properties = new ShardingProperties();
        Map<String, ShardingProperties.PhysicalDataSource> map = new LinkedHashMap<>();
        for (String name : names) {
            map.put(name, new ShardingProperties.PhysicalDataSource());
        }
        properties.setDataSources(map);
        properties.setSchema("sharding/sharding-databases/schema.sql");
        return properties;
    }

    private static PhysicalDataSourceRegistry newRegistry(Map<String, DruidDataSource> pools) throws Exception {
        var constructor = PhysicalDataSourceRegistry.class.getDeclaredConstructor(Map.class);
        constructor.setAccessible(true);
        return constructor.newInstance(pools);
    }
}
