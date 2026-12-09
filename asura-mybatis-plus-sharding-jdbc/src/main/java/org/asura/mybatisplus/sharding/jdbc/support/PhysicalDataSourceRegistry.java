package org.asura.mybatisplus.sharding.jdbc.support;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import com.alibaba.druid.pool.DruidDataSource;

import org.asura.mybatisplus.sharding.jdbc.config.ShardingProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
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
        Map<String, DruidDataSource> created = new LinkedHashMap<>();
        try {
            properties.getDataSources().forEach((name, config) -> created.put(name, build(name, config)));
            for (Map.Entry<String, DruidDataSource> entry : created.entrySet()) {
                initSchema(entry.getKey(), entry.getValue(), properties.getSchema());
            }
            return new PhysicalDataSourceRegistry(created);
        } catch (RuntimeException e) {
            created.values().forEach(DruidDataSource::close);
            throw e;
        }
    }

    private static DruidDataSource build(String name, ShardingProperties.PhysicalDataSource config) {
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
        } catch (SQLException e) {
            throw new IllegalStateException("物理库 " + name + " 执行建表脚本失败", e);
        }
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
