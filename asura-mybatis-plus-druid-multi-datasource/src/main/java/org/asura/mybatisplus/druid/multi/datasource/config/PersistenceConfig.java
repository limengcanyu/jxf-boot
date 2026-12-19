package org.asura.mybatisplus.druid.multi.datasource.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.BlockAttackInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus 装配。
 *
 * <p>不手写 {@code SqlSessionFactory}：starter 的自动配置会自动拿 {@code @Primary} 的数据源，
 * 手写一个反而容易和自动配置的另一个实例打架（两个 SqlSessionFactory，Mapper 绑到不是路由的那个）。
 */
@Configuration(proxyBeanMethods = false)
@MapperScan("org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence")
public class PersistenceConfig {

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        // 分页方言必须显式指定；多数据源下不能依赖“自动探测”，探测时只会拿默认库
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        interceptor.addInnerInterceptor(new BlockAttackInnerInterceptor());
        return interceptor;
    }
}
