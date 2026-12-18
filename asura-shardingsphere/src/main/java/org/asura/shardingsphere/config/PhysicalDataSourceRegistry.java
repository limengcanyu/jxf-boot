package org.asura.shardingsphere.config;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import com.alibaba.druid.pool.DruidDataSource;

import org.asura.shardingsphere.config.ShardingProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptException;
import org.springframework.jdbc.datasource.init.ScriptUtils;

/**
 * 物理库持有者：建池、跑建表脚本、对外暴露"分片名 → DataSource"，并提供直连计数。
 *
 * <p>计数接口是给人看的：不翻 SQL 日志也能确认一条数据落在哪个物理库的哪张表上。
 */
public class PhysicalDataSourceRegistry implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(PhysicalDataSourceRegistry.class);

    /**
     * 物理表名白名单。{@link #countRows} 要把表名拼进 SQL（标识符没法用占位符），
     * 调用方目前只传元数据里的表名，但方法本身是 public——留一道闸，别让人从外面传进半句 SQL。
     */
    private static final Pattern TABLE_NAME = Pattern.compile("^[A-Za-z0-9_]{1,64}$");

    private final Map<String, DruidDataSource> dataSources;

    private PhysicalDataSourceRegistry(Map<String, DruidDataSource> dataSources) {
        this.dataSources = dataSources;
    }

    /**
     * 建池 + 在每个物理库上执行建表脚本。
     *
     * <p>顺序不能颠倒：ShardingSphere 建逻辑数据源时要读物理元数据，表不存在直接
     * {@code TableNotFoundException}。
     */
    public static PhysicalDataSourceRegistry create(ShardingProperties properties) {
        return create(properties, PhysicalDataSourceRegistry::build);
    }

    /**
     * 同 {@link #create(ShardingProperties)}，但连接池由调用方造。
     *
     * <p>唯一的用途是单测：想覆盖"建表脚本按库执行 / 失败回滚"必须能拿到一个不连库的池，
     * 生产路径永远走 {@link #build}。
     */
    static PhysicalDataSourceRegistry create(ShardingProperties properties,
                                             BiFunction<String, ShardingProperties.PhysicalDataSource, DruidDataSource> poolFactory) {
        Map<String, DruidDataSource> created = new LinkedHashMap<>();
        try {
            properties.getDataSources().forEach((name, config) -> created.put(name, poolFactory.apply(name, config)));
            for (Map.Entry<String, DruidDataSource> entry : created.entrySet()) {
                initSchema(entry.getKey(), entry.getValue(), properties.getSchema());
            }
            return new PhysicalDataSourceRegistry(created);
        } catch (RuntimeException e) {
            created.values().forEach(DruidDataSource::close);
            throw e;
        }
    }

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
        // Druid 默认 testWhileIdle=true，不给 validationQuery 会一直刷 ERROR
        dataSource.setValidationQuery(config.getValidationQuery());
        try {
            dataSource.init();
        } catch (SQLException e) {
            throw new IllegalStateException("物理库 " + name + " 初始化失败：" + config.getUrl(), e);
        }
        return dataSource;
    }

    /**
     * 执行建表脚本。允许按物理库拆分：{@code schema.sql} 之外若存在 {@code schema-ds_1.sql}，
     * 该库就用自己的脚本——分库规格下 t_customer 只该出现在 ds_0，不能两个库都建。
     */
    static void initSchema(String name, DataSource dataSource, String schemaLocation) {
        String perDataSource = perDataSourceScript(schemaLocation, name);
        ClassPathResource resource = new ClassPathResource(perDataSource);
        if (!resource.exists()) {
            resource = new ClassPathResource(schemaLocation);
        }
        String scriptPath = resource.getPath();
        try (Connection connection = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(connection, resource);
            log.info("物理库 {} 建表完成：{}", name, scriptPath);
        } catch (SQLException | ScriptException e) {
            // 只 catch SQLException 不够：脚本里的 DDL 写错时 ScriptUtils 抛的是
            // ScriptException（RuntimeException），异常会绕过这里直接冒到启动流程，
            // 日志里就只剩一句 SQL 语法错，看不出是哪个库、哪个脚本
            throw new IllegalStateException("物理库 " + name + " 执行建表脚本失败：" + scriptPath, e);
        }
    }

    /**
     * {@code sharding/x/schema.sql} + {@code ds_1} → {@code sharding/x/schema-ds_1.sql}。
     *
     * <p>只替换结尾那个 {@code .sql}：用 {@code String.replace} 会把路径里所有 {@code .sql} 都换掉，
     * 目录名恰好含 {@code .sql} 时生成一个不存在的路径，而"脚本不存在"会静默回退到共享脚本——
     * 分库规格下两个库就都建了全套表，症状是广播表之外的表在"不该有它的库"里也有。
     */
    private static String perDataSourceScript(String schemaLocation, String name) {
        if (!schemaLocation.endsWith(".sql")) {
            return schemaLocation + "-" + name;
        }
        return schemaLocation.substring(0, schemaLocation.length() - ".sql".length()) + "-" + name + ".sql";
    }

    /**
     * 交给 ShardingSphere 的物理数据源，key 必须与规则文件里的引用一致。
     */
    public Map<String, DataSource> asDataSourceMap() {
        return Map.copyOf(dataSources);
    }

    public List<String> names() {
        return List.copyOf(dataSources.keySet());
    }

    /**
     * 列出某个物理库里的所有表。
     *
     * <p>MySQL 把「库」放在 catalog 而不是 schema，{@code getSchema()} 返回 null；只传 schema 会让
     * 元数据查询跨到同实例的其他库上去，表名从别的库漏进来。两个都传，哪种数据库都只看到自己。
     */
    public List<String> listTables(String dataSourceName) {
        DruidDataSource dataSource = dataSources.get(dataSourceName);
        if (dataSource == null) {
            throw new IllegalArgumentException("未知的物理库：" + dataSourceName);
        }
        try (Connection connection = dataSource.getConnection()) {
            String catalog = connection.getCatalog();
            String schema = connection.getSchema();
            try (ResultSet resultSet = connection.getMetaData()
                    .getTables(catalog, schema, "%", new String[] {"TABLE"})) {
                List<String> tables = new ArrayList<>();
                while (resultSet.next()) {
                    tables.add(resultSet.getString("TABLE_NAME").toLowerCase());
                }
                return tables;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("列出 " + dataSourceName + " 的表失败", e);
        }
    }

    /**
     * 直连物理表数行数。
     */
    public long countRows(String dataSourceName, String table) {
        if (table == null || !TABLE_NAME.matcher(table).matches()) {
            throw new IllegalArgumentException("非法表名：" + table);
        }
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
