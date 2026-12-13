package org.asura.mybatisplus.sharding.jdbc.config;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 分片相关的全部外部配置：物理库清单、规则文件、建表脚本。
 *
 * <p>物理库刻意放在 Spring 配置里而不是写进 ShardingSphere 的 YAML：连接池归 Spring 管，
 * 换环境只改 {@code application.yaml}，分片规则文件保持不动。
 */
@ConfigurationProperties(prefix = "asura.sharding")
public class ShardingProperties {

    /**
     * 逻辑库名，必须与分片规则文件里的 databaseName 一致。
     */
    private String databaseName = "sharding_db";

    /**
     * 分片规则文件（classpath）。
     */
    private String rules = "sharding-rules.yaml";

    /**
     * 物理表建表脚本（classpath），每个物理库都会执行一遍。
     */
    private String schema = "db/schema.sql";

    /**
     * key 是分片节点名（ds_0 / ds_1），必须与规则文件 actualDataNodes 里的前缀一致。
     */
    private Map<String, PhysicalDataSource> dataSources = new LinkedHashMap<>();

    public String getDatabaseName() {
        return databaseName;
    }

    public void setDatabaseName(String databaseName) {
        this.databaseName = databaseName;
    }

    public String getRules() {
        return rules;
    }

    public void setRules(String rules) {
        this.rules = rules;
    }

    public String getSchema() {
        return schema;
    }

    public void setSchema(String schema) {
        this.schema = schema;
    }

    public Map<String, PhysicalDataSource> getDataSources() {
        return dataSources;
    }

    public void setDataSources(Map<String, PhysicalDataSource> dataSources) {
        this.dataSources = dataSources;
    }

    /**
     * 单个物理库的连接池参数。
     */
    public static class PhysicalDataSource {

        private String url;

        private String driverClassName = "com.mysql.cj.jdbc.Driver";

        private String username;

        private String password;

        private int initialSize = 1;

        private int minIdle = 1;

        private int maxActive = 8;

        private String validationQuery = "SELECT 1";

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }

        public String getDriverClassName() {
            return driverClassName;
        }

        public void setDriverClassName(String driverClassName) {
            this.driverClassName = driverClassName;
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public int getInitialSize() {
            return initialSize;
        }

        public void setInitialSize(int initialSize) {
            this.initialSize = initialSize;
        }

        public int getMinIdle() {
            return minIdle;
        }

        public void setMinIdle(int minIdle) {
            this.minIdle = minIdle;
        }

        public int getMaxActive() {
            return maxActive;
        }

        public void setMaxActive(int maxActive) {
            this.maxActive = maxActive;
        }

        public String getValidationQuery() {
            return validationQuery;
        }

        public void setValidationQuery(String validationQuery) {
            this.validationQuery = validationQuery;
        }
    }
}
