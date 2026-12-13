package org.asura.mybatisplus.sharding.jdbc.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.BlockAttackInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus 装配。
 *
 * <p>不手写 {@code SqlSessionFactory}：starter 的自动配置会拿 {@code @Primary} 的 ShardingSphere 数据源，
 * 手写一个反而会造出第二个工厂，Mapper 绑到哪个全看运气。
 */
@Configuration(proxyBeanMethods = false)
@MapperScan("org.asura.mybatisplus.sharding.jdbc.infrastructure.persistence.mapper")
public class PersistenceConfig {

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        // 分页方言要和物理库一致，ShardingSphere 再按它做归并改写
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        // 全表 update/delete 直接拦掉：分片后一条全表写会放大成 N 个库 × M 张表
        interceptor.addInnerInterceptor(new BlockAttackInnerInterceptor());
        return interceptor;
    }
}
