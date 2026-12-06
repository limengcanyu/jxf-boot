package org.asura.mybatisplus.druid.multi.datasource.config;

import com.alibaba.druid.spring.boot4.autoconfigure.DruidDataSourceBuilder;
import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.spring.MybatisSqlSessionFactoryBean;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.type.JdbcType;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import javax.sql.DataSource;
import java.util.HashMap;
import java.util.Map;

/**
 * <p>Description: Mybatis-Plus 多数据源配置类（MyBatis-Plus 3.5.x）</p>
 *
 * @author Rock Jiang
 * @version 2.0
 * @date 2018/5/24 0024
 */
@Configuration
@MapperScan({
        "com.spring.boot.mybatisplus.druid.multi.datasource.artanis.dao.mapper",
        "com.spring.boot.mybatisplus.druid.multi.datasource.samuro.dao.mapper",
        "com.spring.boot.mybatisplus.druid.multi.datasource.valeera.dao.mapper"
})
public class MybatisPlusConfig {

    /**
     * MyBatis-Plus 3.5 统一拦截器：分页 + 乐观锁
     */
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        return interceptor;
    }

    @Bean(name = "dbArtanis")
    @ConfigurationProperties(prefix = "spring.datasource.druid.artanis")
    public DataSource dbArtanis() {
        return DruidDataSourceBuilder.create().build();
    }

    @Bean(name = "dbSamuro")
    @ConfigurationProperties(prefix = "spring.datasource.druid.samuro")
    public DataSource dbSamuro() {
        return DruidDataSourceBuilder.create().build();
    }

    @Bean(name = "dbValeera")
    @ConfigurationProperties(prefix = "spring.datasource.druid.valeera")
    public DataSource dbValeera() {
        return DruidDataSourceBuilder.create().build();
    }

    /**
     * 动态数据源配置
     */
    @Bean
    @Primary
    public DataSource multipleDataSource(@Qualifier("dbArtanis") DataSource dbArtanis,
                                         @Qualifier("dbSamuro") DataSource dbSamuro,
                                         @Qualifier("dbValeera") DataSource dbValeera) {
        Map<Object, Object> targetDataSources = new HashMap<>();
        targetDataSources.put(DBTypeEnum.dbArtanis.getValue(), dbArtanis);
        targetDataSources.put(DBTypeEnum.dbSamuro.getValue(), dbSamuro);
        targetDataSources.put(DBTypeEnum.dbValeera.getValue(), dbValeera);

        MultiDataSource multiDataSource = new MultiDataSource();
        multiDataSource.setTargetDataSources(targetDataSources);
        multiDataSource.setDefaultTargetDataSource(dbArtanis);
        return multiDataSource;
    }

    @Bean("sqlSessionFactory")
    public SqlSessionFactory sqlSessionFactory(@Qualifier("multipleDataSource") DataSource dataSource) throws Exception {
        MybatisSqlSessionFactoryBean sqlSessionFactory = new MybatisSqlSessionFactoryBean();
        sqlSessionFactory.setDataSource(dataSource);

        MybatisConfiguration configuration = new MybatisConfiguration();
        configuration.setJdbcTypeForNull(JdbcType.NULL);
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.setCacheEnabled(false);
        sqlSessionFactory.setConfiguration(configuration);
        sqlSessionFactory.setPlugins(mybatisPlusInterceptor());
        return sqlSessionFactory.getObject();
    }
}