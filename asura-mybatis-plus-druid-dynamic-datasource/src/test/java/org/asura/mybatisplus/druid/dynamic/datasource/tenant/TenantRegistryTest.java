package org.asura.mybatisplus.druid.dynamic.datasource.tenant;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import com.alibaba.druid.pool.DruidDataSource;
import com.baomidou.dynamic.datasource.DynamicRoutingDataSource;
import com.baomidou.dynamic.datasource.creator.DataSourceProperty;
import com.baomidou.dynamic.datasource.creator.DefaultDataSourceCreator;
import com.baomidou.dynamic.datasource.ds.ItemDataSource;
import org.asura.mybatisplus.druid.dynamic.datasource.config.TenantProperties;
import org.asura.mybatisplus.druid.dynamic.datasource.tenant.exception.DuplicateTenantException;
import org.asura.mybatisplus.druid.dynamic.datasource.tenant.exception.InvalidTenantException;
import org.asura.mybatisplus.druid.dynamic.datasource.tenant.exception.TenantLimitExceededException;
import org.asura.mybatisplus.druid.dynamic.datasource.tenant.exception.UnknownTenantException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 租户库注册表：外部输入只能用来查表，不许拼 URL。
 *
 * <p>这里用真实的 {@link DynamicRoutingDataSource} 装 mock 池子，而不是整层 mock：
 * {@code addDataSource} 内部会把池子包成 {@code ItemDataSource}，池指标能不能取到、
 * 回滚时有没有真的移除，只有走真实容器类才验证得了。
 */
class TenantRegistryTest {

    private DynamicRoutingDataSource routing;
    private DefaultDataSourceCreator creator;
    private TenantSchema schema;
    private TenantProperties properties;

    private static DruidDataSource druid() {
        DruidDataSource druid = new DruidDataSource();
        druid.setMaxActive(8);
        return druid;
    }

    @BeforeEach
    void setUp() {
        routing = new DynamicRoutingDataSource(java.util.List.of());
        routing.addDataSource("platform", druid());
        creator = mock(DefaultDataSourceCreator.class);
        schema = mock(TenantSchema.class);
        properties = new TenantProperties("X-Tenant-Id", "platform", 8,
                List.of("platform", "tenant_a"),
                "jdbc:mysql://127.0.0.1:3306/{tenant}?createDatabaseIfNotExist=true",
                "com.mysql.cj.jdbc.Driver", "root", "PassW0rd321");
    }

    private TenantRegistry registry() {
        return new TenantRegistry(routing, creator, properties, schema);
    }

    @Test
    @DisplayName("主数据源不是 DynamicRoutingDataSource 直接拒绝启动")
    void rejectsNonRoutingDataSource() {
        assertThatThrownBy(() -> new TenantRegistry(mock(DataSource.class), creator, properties, schema))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DynamicRoutingDataSource");
    }

    @Test
    @DisplayName("asura.tenant.primary 指向未定义的数据源时拒绝启动")
    void rejectsUnknownPrimary() {
        routing = new DynamicRoutingDataSource(java.util.List.of());
        routing.addDataSource("tenant_a", druid());

        assertThatThrownBy(this::registry)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("未定义的数据源");
    }

    @Test
    @DisplayName("keys 排序、exists 只认已注册的库")
    void listsAndChecksDataSources() {
        routing.addDataSource("tenant_b", druid());
        routing.addDataSource("tenant_a", druid());

        TenantRegistry registry = registry();

        assertThat(registry.keys()).containsExactly("platform", "tenant_a", "tenant_b");
        assertThat(registry.exists("tenant_a")).isTrue();
        assertThat(registry.exists("ghost")).isFalse();
        assertThat(registry.exists(null)).isFalse();
        assertThat(registry.primary()).isEqualTo("platform");
        assertThat(registry.isBuiltin("tenant_a")).isTrue();
        assertThat(registry.isBuiltin("tenant_b")).isFalse();
    }

    @Test
    @DisplayName("register 用模板拼 URL、建池、注册、建表，顺序不能反")
    void registerCreatesPoolAndSchema() {
        DruidDataSource created = druid();
        when(creator.createDataSource(any(DataSourceProperty.class))).thenReturn(created);

        TenantRegistry registry = registry();
        registry.register("fresh_co", "新公司");

        ArgumentCaptor<DataSourceProperty> property = ArgumentCaptor.forClass(DataSourceProperty.class);
        verify(creator).createDataSource(property.capture());
        assertThat(property.getValue().getPoolName()).isEqualTo("fresh_co");
        assertThat(property.getValue().getUrl()).endsWith("/fresh_co?createDatabaseIfNotExist=true");
        assertThat(property.getValue().getUsername()).isEqualTo("root");
        // 驱动与口令漏传时 Druid 会按 URL 自己猜驱动、口令为空——连接会在第一次 SQL 才失败，
        // 那时错误信息与"配置写错了"完全对不上
        assertThat(property.getValue().getDriverClassName()).isEqualTo("com.mysql.cj.jdbc.Driver");
        assertThat(property.getValue().getPassword()).isEqualTo("PassW0rd321");
        verify(schema).initialize(created, "fresh_co");
        assertThat(registry.exists("fresh_co")).isTrue();
    }

    @Test
    @DisplayName("key 不符合白名单格式时 400，且不建池")
    void rejectsInvalidKeys() {
        TenantRegistry registry = registry();

        assertThatThrownBy(() -> registry.register(null, "x")).isInstanceOf(InvalidTenantException.class);
        assertThatThrownBy(() -> registry.register("ab", "x")).isInstanceOf(InvalidTenantException.class);
        assertThatThrownBy(() -> registry.register("1abc", "x")).isInstanceOf(InvalidTenantException.class);
        assertThatThrownBy(() -> registry.register("Bad-Key", "x")).isInstanceOf(InvalidTenantException.class);
        assertThatThrownBy(() -> registry.register("a".repeat(33), "x")).isInstanceOf(InvalidTenantException.class);
    }

    @Test
    @DisplayName("重复开库 409")
    void rejectsDuplicateTenant() {
        assertThatThrownBy(() -> registry().register("platform", "重复"))
                .isInstanceOf(DuplicateTenantException.class);
    }

    @Test
    @DisplayName("超过 max-tenants 后 409，且不会建池")
    void rejectsWhenLimitReached() {
        properties = new TenantProperties("X-Tenant-Id", "platform", 1,
                List.of("platform"), "jdbc:mysql://127.0.0.1:3306/{tenant}",
                "com.mysql.cj.jdbc.Driver", "root", "PassW0rd321");

        assertThatThrownBy(() -> registry().register("fresh_co", "超限"))
                .isInstanceOf(TenantLimitExceededException.class);
    }

    @Test
    @DisplayName("建表失败要回滚：池子从路由里摘掉，不留下半开的库")
    void rollsBackWhenSchemaFails() {
        // 用 mock 而不是真实 Druid：真实池没 init 时 close() 是幂等空操作，只有 mock 才验证得到"真的关了"
        DruidDataSource created = mock(DruidDataSource.class);
        when(creator.createDataSource(any(DataSourceProperty.class))).thenReturn(created);
        doThrow(new IllegalStateException("建表失败")).when(schema).initialize(any(), anyString());

        TenantRegistry registry = registry();

        assertThatThrownBy(() -> registry.register("fresh_co", "新公司"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("建表失败");
        assertThat(registry.exists("fresh_co")).isFalse();
        // 池已经从路由里摘掉了，但连接还开在 Druid 里——不 close 就是每次失败泄漏一组连接。
        // removeDataSource 自己也会关一次（ItemDataSource.close 转调真实池），所以是"至少一次"，不是"恰好一次"
        verify(created, org.mockito.Mockito.atLeastOnce()).close();
    }

    @Test
    @DisplayName("下线租户：不存在的 404，内置库 400，普通库真删")
    void removesOnlyNonBuiltinTenants() {
        routing.addDataSource("fresh_co", druid());
        routing.addDataSource("tenant_a", druid());
        TenantRegistry registry = registry();

        assertThatThrownBy(() -> registry.remove("ghost")).isInstanceOf(UnknownTenantException.class);
        assertThatThrownBy(() -> registry.remove("tenant_a")).isInstanceOf(InvalidTenantException.class)
                .hasMessageContaining("内置租户库不允许下线");

        registry.remove("fresh_co");

        assertThat(registry.exists("fresh_co")).isFalse();
    }

    @Test
    @DisplayName("下线租户要把池真的关掉：只从路由里摘掉，连接池还占着连接")
    void removeClosesThePool() {
        DruidDataSource victim = mock(DruidDataSource.class);
        routing.addDataSource("fresh_co", victim);
        TenantRegistry registry = registry();

        registry.remove("fresh_co");

        verify(victim, org.mockito.Mockito.atLeastOnce()).close();
    }

    @Test
    @DisplayName("关池失败只记日志，不能把下线/回滚流程一起炸掉")
    void closeFailureIsSwallowed() {
        DruidDataSource stubborn = mock(DruidDataSource.class);
        doThrow(new RuntimeException("close failed")).when(stubborn).close();

        // 直接打私有方法：removeDataSource 自己也会关一次池，异常在那层就已经冒出来了
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(registry(), "closeQuietly", stubborn);

        verify(stubborn).close();
    }

    @Test
    @DisplayName("启动时对每个已注册库跑一遍建表")
    void initializeSchemasTouchesEveryDataSource() {
        routing.addDataSource("tenant_a", druid());

        registry().initializeSchemas();

        verify(schema, org.mockito.Mockito.times(2)).initialize(any(DataSource.class), anyString());
    }

    @Test
    @DisplayName("两个请求同时开同名租户：只有一个成功，不会互相覆盖数据源")
    void concurrentRegisterCreatesExactlyOneTenant() throws Exception {
        when(creator.createDataSource(any(DataSourceProperty.class))).thenAnswer(invocation -> druid());
        TenantRegistry registry = registry();

        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> results = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    try {
                        registry.register("fresh_co", "并发开库");
                        return "ok";
                    } catch (DuplicateTenantException e) {
                        return "duplicate";
                    }
                }));
            }
            start.countDown();

            List<String> outcomes = new ArrayList<>();
            for (Future<String> result : results) {
                outcomes.add(result.get(10, TimeUnit.SECONDS));
            }

            // exists() 与 addDataSource() 之间是 check-then-act：不加锁时多个线程都能过检查，
            // 后到的会覆盖前一个注册的池，前一个的池既没关也从路由里消失
            assertThat(outcomes).containsOnlyOnce("ok");
            verify(schema, times(1)).initialize(any(DataSource.class), eq("fresh_co"));
            assertThat(registry.keys()).contains("fresh_co");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("被 ItemDataSource 包住的池，指标要穿透到真 Druid，否则永远是 -1")
    void metricsPenetrateItemDataSource() {
        DruidDataSource real = druid();
        // dynamic-datasource 4.x 的 creator 会把池包成 ItemDataSource，运行时开的租户都是这个形态
        routing.addDataSource("tenant_a", new ItemDataSource("tenant_a", real, real, null, null, null));

        TenantRegistry.PoolSnapshot snapshot = registry().metrics().get("tenant_a");

        assertThat(snapshot.max()).isEqualTo(8);
    }

    @Test
    @DisplayName("数据源没被 ItemDataSource 包过时按原样返回；不是 Druid 就跳过关池，不炸")
    void handlesDataSourceWithoutItemWrapper() {
        DataSource raw = mock(DataSource.class);
        TenantRegistry registry = registry();

        Object unwrapped = org.springframework.test.util.ReflectionTestUtils
                .invokeMethod(registry, "unwrap", raw);

        assertThat(unwrapped).isSameAs(raw);
        // 非 Druid 数据源不归这里关，方法应该安静返回
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(registry, "closeQuietly", raw);
    }

    @Test
    @DisplayName("池指标取 Druid 真池；不是 Druid 时明确给 -1，而不是假数据")
    void metricsComeFromDruidPool() {
        routing.addDataSource("tenant_a", mock(DataSource.class));

        Map<String, TenantRegistry.PoolSnapshot> metrics = registry().metrics();

        assertThat(metrics.get("platform").max()).isEqualTo(8);
        assertThat(metrics.get("tenant_a")).isEqualTo(new TenantRegistry.PoolSnapshot(-1, -1, -1, -1, -1));
    }
}
