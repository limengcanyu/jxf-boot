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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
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
    void createBuildsEveryPoolAndRunsSchemaBeforeHandingOutTheRegistry() {
        DruidDataSource ds0 = mock(DruidDataSource.class);
        DruidDataSource ds1 = mock(DruidDataSource.class);
        Map<String, DruidDataSource> pools = new LinkedHashMap<>();
        pools.put("ds_0", ds0);
        pools.put("ds_1", ds1);
        ShardingProperties properties = twoDataSources();

        PhysicalDataSourceRegistry registry = PhysicalDataSourceRegistry.create(
                properties, (name, config) -> pools.get(name), (name, ds, schema) -> {
                    // 建表针对的是「刚建好的那个池」，且必须在交出注册表之前完成
                    // （ShardingSphere 建逻辑源时要读物理元数据，表不存在直接 TableNotFoundException）
                    assertThat(ds).isSameAs(pools.get(name));
                    assertThat(schema).isEqualTo("db/schema.sql");
                });

        assertThat(registry.names()).containsExactly("ds_0", "ds_1");
        assertThat(registry.asDataSourceMap()).containsOnlyKeys("ds_0", "ds_1");
        verify(ds0, never()).close();
        verify(ds1, never()).close();
    }

    @Test
    void createClosesEveryPoolWhenSchemaInitializationFailsHalfway() {
        DruidDataSource ds0 = mock(DruidDataSource.class);
        DruidDataSource ds1 = mock(DruidDataSource.class);
        Map<String, DruidDataSource> pools = new LinkedHashMap<>();
        pools.put("ds_0", ds0);
        pools.put("ds_1", ds1);

        assertThatThrownBy(() -> PhysicalDataSourceRegistry.create(
                twoDataSources(), (name, config) -> pools.get(name), (name, ds, schema) -> {
                    if ("ds_1".equals(name)) {
                        throw new IllegalStateException("物理库 ds_1 执行建表脚本失败");
                    }
                }))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ds_1");

        // 半成品池子必须关掉，否则失败重启的进程会一直占着连接
        verify(ds0).close();
        verify(ds1).close();
    }

    @Test
    void countRowsRejectsTableNameThatIsConcatenatedIntoSql() throws Exception {
        Map<String, DruidDataSource> pools = new LinkedHashMap<>();
        pools.put("ds_0", mock(DruidDataSource.class));
        PhysicalDataSourceRegistry registry = registryWith(pools);

        assertThatThrownBy(() -> registry.countRows("ds_0", "t_order_0; DROP TABLE t_order_1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("非法表名");
        assertThatThrownBy(() -> registry.countRows("ds_0", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("非法表名");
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

    @Test
    void createBuildsARealDruidPoolWithoutConnectingEagerly() {
        ShardingProperties.PhysicalDataSource ds = new ShardingProperties.PhysicalDataSource();
        // initialSize=0 时 Druid 的 init() 不建物理连接，所以池子建得起来；
        // 注意别让它去连一个死端口：Druid 默认 maxWait=-1、breakAfterAcquireFailure=false，
        // getConnection 会无限重试，把单测直接挂死
        ds.setUrl("jdbc:mysql://127.0.0.1:1/asura_shard_0?connectTimeout=200&socketTimeout=200");
        ds.setDriverClassName("com.mysql.cj.jdbc.Driver");
        ds.setInitialSize(0);
        // minIdle 也要给 0：Druid 的创建线程会按 minIdle 补连接，而它连不上时会一直重试
        ds.setMinIdle(0);
        // 下面几项给非默认值：Druid 的默认 maxActive 是 8，用默认值做断言等于没断言
        ds.setUsername("shard_user");
        ds.setPassword("shard_pwd");
        ds.setMaxActive(7);
        ds.setValidationQuery("SELECT 1");
        ShardingProperties properties = new ShardingProperties();
        properties.setDataSources(Map.of("ds_0", ds));

        PhysicalDataSourceRegistry registry = PhysicalDataSourceRegistry.create(
                properties, PhysicalDataSourceRegistry::build, (name, dataSource, schema) -> { });

        try {
            assertThat(registry.names()).containsExactly("ds_0");
            // 池参数要逐项回读：任何一条 setter 被删掉，这里立刻红。
            // 只断言 names() 的话，池子会带着空 URL / 空口令 / 默认 maxActive 建起来，
            // 直到第一次取连接才炸，而那时报的是"连不上"，跟真正的原因对不上
            DruidDataSource pool = (DruidDataSource) registry.asDataSourceMap().get("ds_0");
            assertThat(pool.getName()).isEqualTo("ds_0");
            assertThat(pool.getUrl()).isEqualTo(ds.getUrl());
            assertThat(pool.getUsername()).isEqualTo("shard_user");
            assertThat(pool.getPassword()).isEqualTo("shard_pwd");
            assertThat(pool.getInitialSize()).isZero();
            assertThat(pool.getMinIdle()).isZero();
            assertThat(pool.getMaxActive()).isEqualTo(7);
            assertThat(pool.getValidationQuery()).isEqualTo("SELECT 1");
        } finally {
            registry.close();
        }
    }

    @Test
    void initSchemaExecutesTheScriptOverTheGivenConnection() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        Statement statement = mock(Statement.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.createStatement()).thenReturn(statement);
        // ScriptUtils 会按 getMoreResults()/getUpdateCount() 判断“还有没有结果集”，
        // mock 的 int 默认返回 0（不等于 -1），不打桩就会在它里面死循环
        when(statement.getMoreResults()).thenReturn(false);
        when(statement.getUpdateCount()).thenReturn(-1);
        Method initSchema = PhysicalDataSourceRegistry.class
                .getDeclaredMethod("initSchema", String.class, DataSource.class, String.class);
        initSchema.setAccessible(true);

        initSchema.invoke(null, "ds_0", dataSource, "db/schema.sql");

        // schema.sql 里是两条 CREATE TABLE IF NOT EXISTS
        verify(statement, times(2)).execute(anyString());
        verify(statement).close();
    }

    @Test
    void initSchemaAlsoReportsScriptErrors() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        // 脚本里的 SQL 写错时 ScriptUtils 抛的是 ScriptException（RuntimeException），
        // 只 catch SQLException 就会丢掉库名
        when(connection.createStatement()).thenThrow(new SQLException("You have an error in your SQL syntax"));
        Method initSchema = PhysicalDataSourceRegistry.class
                .getDeclaredMethod("initSchema", String.class, DataSource.class, String.class);
        initSchema.setAccessible(true);

        assertThatThrownBy(() -> initSchema.invoke(null, "ds_0", dataSource, "db/schema.sql"))
                .isInstanceOf(InvocationTargetException.class)
                .cause()
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ds_0")
                .hasMessageContaining("建表脚本失败");
    }

    private static ShardingProperties twoDataSources() {
        ShardingProperties.PhysicalDataSource ds = new ShardingProperties.PhysicalDataSource();
        ds.setUrl("jdbc:mysql://127.0.0.1:1/asura_shard_0");
        Map<String, ShardingProperties.PhysicalDataSource> map = new LinkedHashMap<>();
        map.put("ds_0", ds);
        map.put("ds_1", ds);
        ShardingProperties properties = new ShardingProperties();
        properties.setDataSources(map);
        return properties;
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