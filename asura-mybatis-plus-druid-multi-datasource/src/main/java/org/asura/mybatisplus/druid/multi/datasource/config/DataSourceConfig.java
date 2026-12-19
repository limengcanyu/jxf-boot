package org.asura.mybatisplus.druid.multi.datasource.config;

import java.util.Map;

import javax.sql.DataSource;

import com.alibaba.druid.spring.boot4.autoconfigure.DruidDataSourceBuilder;

import org.asura.mybatisplus.druid.multi.datasource.datasource.Database;
import org.asura.mybatisplus.druid.multi.datasource.datasource.RoutingDataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * 三个物理数据源 + 一个路由数据源。
 *
 * <p>路由数据源打 {@code @Primary}，MP 的自动配置、事务管理器、HealthyIndicator 都拿它，
 * 业务代码只需要关心 {@code @UseDataSource}。
 */
@Configuration(proxyBeanMethods = false)
public class DataSourceConfig {

    @Bean
    @ConfigurationProperties("asura.datasource.user")
    public DataSource userDataSource() {
        return DruidDataSourceBuilder.create().build();
    }

    @Bean
    @ConfigurationProperties("asura.datasource.company")
    public DataSource companyDataSource() {
        return DruidDataSourceBuilder.create().build();
    }

    @Bean
    @ConfigurationProperties("asura.datasource.order")
    public DataSource orderDataSource() {
        return DruidDataSourceBuilder.create().build();
    }

    @Bean
    @Primary
    public DataSource dataSource(@Qualifier("userDataSource") DataSource userDataSource,
                                 @Qualifier("companyDataSource") DataSource companyDataSource,
                                 @Qualifier("orderDataSource") DataSource orderDataSource) {
        RoutingDataSource routing = new RoutingDataSource();
        routing.setTargetDataSources(Map.of(
                Database.USER, userDataSource,
                Database.COMPANY, companyDataSource,
                Database.ORDER, orderDataSource));
        routing.setDefaultTargetDataSource(userDataSource);
        routing.setLenientFallback(false);
        return routing;
    }
}
