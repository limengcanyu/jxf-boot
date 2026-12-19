package org.asura.mybatisplus.sharding.jdbc.config;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.function.BiFunction;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import com.alibaba.druid.pool.DruidDataSource;

import org.asura.mybatisplus.sharding.jdbc.config.ShardingProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptException;
import org.springframework.jdbc.datasource.init.ScriptUtils;

/**
 * 分片物理库的持有者：负责建池、跑建表脚本、对外暴露分片名 → DataSource。
 *
 * <p>它同时承担一个教学职责——{@link #countRows} 直接连物理库数行数，
 * 用来在接口上证明"这条数据到底落在 ds_0.t_order_0 还是 ds_1.t_order_1"，
 * 不用去翻 ShardingSphere 的 SQL 日志。
 */
public class PhysicalDataSourceRegistry implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(PhysicalDataSourceRegistry.class);

    /** 物理表名只允许字母数字下划线：它会被直接拼进 SQL。 */
    private static final Pattern IDENTIFIER = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]{0,63}$");

    private final Map<String, DruidDataSource> dataSources;

    private PhysicalDataSourceRegistry(Map<String, DruidDataSource> dataSources) {
        this.dataSources = dataSources;
    }

    /**
     * 建池 + 在每个物理库上执行建表脚本。
     *
     * <p>顺序不能颠倒：ShardingSphere 创建逻辑数据源时会读物理元数据，
     * 表不存在直接抛 {@code TableNotFoundException}。
     */
    public static PhysicalDataSourceRegistry create(ShardingProperties properties) {
        return create(properties, PhysicalDataSourceRegistry::build, PhysicalDataSourceRegistry::initSchema);
    }

    /**
     * 建池与建表两步都做成参数：正常启动传默认实现，单测塞 mock 池子与空实现，
     * 从而在没有真库的情况下验证“建表失败要把已经建好的池全关掉”。
     */
    static PhysicalDataSourceRegistry create(ShardingProperties properties,
                                             BiFunction<String, ShardingProperties.PhysicalDataSource,
                                                     DruidDataSource> poolFactory,
                                             SchemaInitializer schemaInitializer) {
        Map<String, DruidDataSource> created = new LinkedHashMap<>();
        try {
            properties.getDataSources().forEach(
                    (name, config) -> created.put(name, poolFactory.apply(name, config)));
            for (Map.Entry<String, DruidDataSource> entry : created.entrySet()) {
                schemaInitializer.init(entry.getKey(), entry.getValue(), properties.getSchema());
            }
            log.info("分片物理库就绪：{}", created.keySet());
            return new PhysicalDataSourceRegistry(created);
        } catch (RuntimeException e) {
            created.values().forEach(DruidDataSource::close);
            throw e;
        }
    }

    /** package-private 仅为单测能单独走通建池这段（真连库会落在 *IT 里）。 */
    static DruidDataSource build(String name, ShardingProperties.PhysicalDataSource config) {
        DruidDataSource dataSource = new DruidDataSource();
        dataSource.setName(name);
        dataSource.setDriverClassName(config.getDriverClassName());
        dataSource.setUrl(config.getUrl());
        dataSource.setUsername(config.getUsername());
        dataSource.setPassword(config.getPassword());
        dataSource.setInitialSize(config.getInitialSize());
        dataSource.setMinIdle(config.getMinIdle());
        dataSource.setMaxActive(config.getMaxActive());
        // Druid 默认 testWhileIdle=true，不给 validationQuery 会一直刷 ERROR 日志
        dataSource.setValidationQuery(config.getValidationQuery());
        try {
            dataSource.init();
        } catch (SQLException e) {
            throw new IllegalStateException("物理库 " + name + " 初始化失败：" + config.getUrl(), e);
        }
        return dataSource;
    }

    private static void initSchema(String name, DataSource dataSource, String schemaLocation) {
        try (Connection connection = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource(schemaLocation));
            log.info("物理库 {} 建表完成：{}", name, schemaLocation);
        } catch (SQLException | ScriptException e) {
            // 只 catch SQLException 是不够的：脚本里的 SQL 写错时 ScriptUtils 抛的是
            // ScriptException（RuntimeException），启动日志里就只剩一个不带库名的异常
            throw new IllegalStateException("物理库 " + name + " 执行建表脚本失败", e);
        }
    }

    /** 建表动作的抽象，只为单测能在没有真库时替换掉。 */
    @FunctionalInterface
    interface SchemaInitializer {

        void init(String name, DataSource dataSource, String schemaLocation);
    }

    /**
     * 交给 ShardingSphere 的物理数据源，key 必须与规则文件的 ds_0 / ds_1 对齐。
     */
    public Map<String, DataSource> asDataSourceMap() {
        return Map.copyOf(dataSources);
    }

    public List<String> names() {
        return List.copyOf(dataSources.keySet());
    }

    /**
     * 直连物理表数行数，用于确认分片落点。
     */
    public long countRows(String dataSourceName, String table) {
        DruidDataSource dataSource = dataSources.get(dataSourceName);
        if (dataSource == null) {
            throw new IllegalArgumentException("未知的物理库：" + dataSourceName);
        }
        // 表名是拼进 SQL 的，不能只看调用方“现在”传的是常量
        if (table == null || !IDENTIFIER.matcher(table).matches()) {
            throw new IllegalArgumentException("非法表名：" + table);
        }
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
            resultSet.next();
            return resultSet.getLong(1);
        } catch (SQLException e) {
            throw new IllegalStateException("统计 " + dataSourceName + "." + table + " 失败", e);
        }
    }

    @Override
    public void close() {
        dataSources.values().forEach(DruidDataSource::close);
    }
}
