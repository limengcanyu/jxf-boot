package org.asura.ddd.structure.infrastructure.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus 装配。
 * <p>
 * 三个插件都是必须的：分页（否则 {@code selectPage} 会退化成全表查询）、
 * 乐观锁（否则"读—改—写"会互相覆盖）、分页方言要显式给（写错方言会导致 count 与 limit 拼错）。
 * <p>
 * 这里不再挂租户插件：本模块讲的是分层，多租户在 {@code asura-postgresql} 里演示，
 * 而且"从请求头取租户 ID 且不校验"的写法会让人以为它是安全机制。
 */
@Configuration
@MapperScan({
        "org.asura.ddd.structure.user.infrastructure.persistence",
        "org.asura.ddd.structure.order.infrastructure.persistence",
        "org.asura.ddd.structure.inventory.infrastructure.persistence"
})
public class MybatisPlusConfig {

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        return interceptor;
    }
}
