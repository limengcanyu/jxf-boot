package org.asura.shardingsphere.config;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 分片相关的全部外部配置：当前规格、规则文件、建表脚本、物理库清单。
 *
 * <p>物理库放 Spring 配置、规则放 ShardingSphere 的 YAML，两边职责分开：换环境只改连接串，
 * 换规格只改 {@code rule-set}，规则文件本身不动。
 */
@ConfigurationProperties(prefix = "asura.sharding")
public class ShardingProperties {

    /**
     * 逻辑库名。规则文件里也写了一个默认值，这里配了就以这里为准（装配时会替换掉规则里的同名项），
     * 这样同一 JVM 里起多个上下文或换库名都不用动 YAML。
     */
    private String databaseName = "sharding_db";

    /**
     * 当前规格名，只用于日志与 {@code GET /api/shards/info} 展示，同时决定下面两个默认路径。
     */
    private String ruleSet = "sharding-tables";

    /**
     * 分片规则文件（classpath），默认 {@code sharding/<ruleSet>/rules.yaml}。
     */
    private String rules;

    /**
     * 物理表建表脚本（classpath），每个物理库都会执行一遍，默认 {@code sharding/<ruleSet>/schema.sql}。
     */
    private String schema;

    /**
     * key 是分片节点名（ds_0 / ds_1 / ds_write / ds_read），必须与规则文件里的引用一致。
     */
    private Map<String, PhysicalDataSource> dataSources = new LinkedHashMap<>();

    public String getDatabaseName() {
        return databaseName;
    }

    public void setDatabaseName(String databaseName) {
        this.databaseName = databaseName;
    }

    public String getRuleSet() {
        return ruleSet;
    }

    public void setRuleSet(String ruleSet) {
        this.ruleSet = ruleSet;
    }

    public String getRules() {
        return rules == null || rules.isBlank() ? "sharding/" + ruleSet + "/rules.yaml" : rules;
    }

    public void setRules(String rules) {
        this.rules = rules;
    }

    public String getSchema() {
        return schema == null || schema.isBlank() ? "sharding/" + ruleSet + "/schema.sql" : schema;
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
