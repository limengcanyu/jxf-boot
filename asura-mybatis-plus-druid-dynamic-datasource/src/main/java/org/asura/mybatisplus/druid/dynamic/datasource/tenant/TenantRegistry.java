package org.asura.mybatisplus.druid.dynamic.datasource.tenant;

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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * 租户库注册表：把"哪些库存在"收在一个地方，外部输入只能用来查表。
 * <p>
 * 原实现直接用请求参数 {@code tenantId} 拼 JDBC URL 再建池——等于把"连哪个库"交给调用方，
 * 也没有数量上限，打几个请求就能把堆撑爆。这里改成：库名必须先在配置里声明或按白名单注册。
 */
@Component
public class TenantRegistry {

    private static final Logger log = LoggerFactory.getLogger(TenantRegistry.class);
    private static final Pattern KEY_PATTERN = Pattern.compile("^[a-z][a-z0-9_]{2,31}$");

    private final DynamicRoutingDataSource routingDataSource;
    private final DefaultDataSourceCreator dataSourceCreator;
    private final TenantProperties properties;
    private final TenantSchema schema;

    public TenantRegistry(DataSource dataSource,
                          DefaultDataSourceCreator dataSourceCreator,
                          TenantProperties properties,
                          TenantSchema schema) {
        if (!(dataSource instanceof DynamicRoutingDataSource routing)) {
            throw new IllegalStateException("期望 DynamicRoutingDataSource，实际是 " + dataSource.getClass());
        }
        this.routingDataSource = routing;
        this.dataSourceCreator = dataSourceCreator;
        this.properties = properties;
        this.schema = schema;
        if (!routingDataSource.getDataSources().containsKey(properties.primary())) {
            throw new IllegalStateException("asura.tenant.primary 指向未定义的数据源：" + properties.primary());
        }
    }

    public String primary() {
        return properties.primary();
    }

    public boolean isBuiltin(String key) {
        return properties.isBuiltin(key);
    }

    public List<String> keys() {
        return routingDataSource.getDataSources().keySet().stream().sorted().toList();
    }

    public boolean exists(String key) {
        return key != null && routingDataSource.getDataSources().containsKey(key);
    }

    /**
     * 运行时开一个租户库：建池 → 注册到路由 → 建表灌种子。任何一步失败都回滚，不留半开的池。
     *
     * <p>{@code synchronized} 不是偷懒：{@code exists(key)} 与 {@code addDataSource} 之间是典型的
     * check-then-act 窗口。两个请求同时开同名租户时，两边都查不到、都去建池，后到的那个会覆盖前一个
     * 注册的数据源；如果它建表失败，回滚还会把前一个刚注册好的库从路由里摘掉。串行化至少把单进程内的
     * 这个窗口关掉；多进程要靠注册表落库/DB 级锁，这个示例没做。
     */
    public synchronized void register(String key, String displayName) {
        validateKey(key);
        if (exists(key)) {
            throw new DuplicateTenantException(key);
        }
        if (keys().size() >= properties.maxTenants()) {
            throw new TenantLimitExceededException(properties.maxTenants());
        }

        DataSourceProperty property = new DataSourceProperty();
        property.setPoolName(key);
        property.setDriverClassName(properties.driverClassName());
        property.setUrl(properties.urlTemplate().replace("{tenant}", key));
        property.setUsername(properties.username());
        property.setPassword(properties.password());

        DataSource created = dataSourceCreator.createDataSource(property);
        try {
            routingDataSource.addDataSource(key, created);
            schema.initialize(created, key);
            log.info("租户库已就绪：{}（{}）", key, displayName);
        } catch (RuntimeException e) {
            routingDataSource.removeDataSource(key);
            closeQuietly(created);
            throw e;
        }
    }

    /**
     * 下线一个租户库。内置库不允许删，避免把 primary 删掉之后整站查不到数据。
     *
     * <p>与 {@link #register} 同一把锁：下线过程中不能让另一个线程把同名租户又开出来。
     */
    public synchronized void remove(String key) {
        if (!exists(key)) {
            throw new UnknownTenantException(key);
        }
        if (properties.isBuiltin(key)) {
            throw new InvalidTenantException("内置租户库不允许下线：" + key);
        }
        DataSource removed = routingDataSource.getDataSources().get(key);
        routingDataSource.removeDataSource(key);
        closeQuietly(removed);
        log.info("租户库已下线：{}", key);
    }

    /**
     * 给配置里声明的每个库建表灌种子（幂等），启动时调用一次。
     */
    public void initializeSchemas() {
        routingDataSource.getDataSources().forEach((key, dataSource) -> schema.initialize(dataSource, key));
    }

    public Map<String, PoolSnapshot> metrics() {
        Map<String, PoolSnapshot> snapshot = new TreeMap<>();
        routingDataSource.getDataSources().forEach((key, dataSource) -> {
            DataSource raw = unwrap(dataSource);
            if (raw instanceof DruidDataSource druid) {
                snapshot.put(key, new PoolSnapshot(druid.getActiveCount(), druid.getPoolingCount(),
                        druid.getMaxActive(), druid.getWaitThreadCount(), druid.getCreateCount()));
            } else {
                snapshot.put(key, PoolSnapshot.unavailable());
            }
        });
        return snapshot;
    }

    private void validateKey(String key) {
        if (key == null || !KEY_PATTERN.matcher(key).matches()) {
            throw new InvalidTenantException("租户 key 只能是小写字母开头、3~32 位的字母/数字/下划线：" + key);
        }
    }

    /**
     * dynamic-datasource 4.x 把每个数据源包成 ItemDataSource，Druid 的池指标要从 realDataSource 读，
     * 直接对 getDataSources() 的 value 做 instanceof DruidDataSource 永远拿到 -1。
     */
    private DataSource unwrap(DataSource dataSource) {
        return dataSource instanceof ItemDataSource item ? item.getRealDataSource() : dataSource;
    }

    private void closeQuietly(DataSource dataSource) {
        if (unwrap(dataSource) instanceof DruidDataSource druid) {
            try {
                druid.close();
            } catch (RuntimeException e) {
                log.warn("关闭数据源失败", e);
            }
        }
    }

    public record PoolSnapshot(int active, int idle, int max, int waiting, long created) {

        static PoolSnapshot unavailable() {
            return new PoolSnapshot(-1, -1, -1, -1, -1);
        }
    }
}
