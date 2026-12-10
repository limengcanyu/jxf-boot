package org.asura.multi.datasource.transaction.config;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * 两个事务管理器：MySQL 为主，MongoDB 为辅。
 *
 * <p>{@code dataSourceTransactionManager} 标了 {@code @Primary}，所以不写
 * {@code transactionManager} 属性的 {@code @Transactional} 默认走它；
 * 要操作 Mongo 时必须显式指定，例如
 * {@code @Transactional(transactionManager = "mongoTransactionManager")}，
 * 或者用本模块的 {@link org.asura.multi.datasource.transaction.annotation.MultiTransactional}
 * 把两个一起开。
 *
 * <p><b>MongoDB 侧是节点能力限制</b>：multi-document 事务只在副本集或分片集群上可用，
 * 单机 standalone 一开事务就报 "Transaction numbers are only allowed on a replica set member or mongos"。
 * {@code asura-test} 的 {@code AbstractMongoIntegrationTest} 因此用 {@code withReplicaSet()} 起容器。
 */
@EnableTransactionManagement
@Configuration
public class DataSourceConfig {

    /** 默认事务管理器（MySQL）。 */
    @Primary
    @Bean("dataSourceTransactionManager")
    public DataSourceTransactionManager dataSourceTransactionManager(HikariDataSource dataSource) {
        return new DataSourceTransactionManager(dataSource);
    }

    /** MongoDB 事务管理器，需要显式指定 {@code transactionManager="mongoTransactionManager"} 才会生效。 */
    @Bean("mongoTransactionManager")
    public MongoTransactionManager mongoTransactionManager(MongoDatabaseFactory mongoDatabaseFactory) {
        return new MongoTransactionManager(mongoDatabaseFactory);
    }
}
