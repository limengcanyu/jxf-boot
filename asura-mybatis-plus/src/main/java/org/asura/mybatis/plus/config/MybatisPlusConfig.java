package org.asura.mybatis.plus.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.BlockAttackInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.apache.ibatis.reflection.MetaObject;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.LocalDateTime;

/**
 * MyBatis-Plus 装配。
 * <p>
 * {@code @MapperScan} 必须指向真实存在的包：老代码写的是 {@code com.spring.boot.mybatis.plus.mapper}
 * （改名前的包），扫不到任何 Mapper，启动时直接 {@code NoSuchBeanDefinitionException}。
 * <p>
 * 插件只留三个，都是"防事故"而非"提性能"的：
 * 分页（漏了它 {@code selectPage} 会退化成全表查询）、乐观锁、防全表更新/删除。
 * {@code IllegalSQLInnerInterceptor} 没有启用：它按字符串规则判断 SQL 合规，
 * 正则会误伤合法语句，示例里开着只会让人以为 MP 在报错。
 */
@Configuration
@MapperScan("org.asura.mybatis.plus.infrastructure.persistence.mapper")
public class MybatisPlusConfig {

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        // 方言必须与真实库一致：写成 H2 时 LIMIT 还能凑巧跑通，但换页参数、count 优化都会走错分支
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        interceptor.addInnerInterceptor(new BlockAttackInnerInterceptor());
        return interceptor;
    }

    /** 自动填充创建/更新时间，字段上的 {@code fill} 才会生效。 */
    @Bean
    public MetaObjectHandler metaObjectHandler() {
        return new MetaObjectHandler() {
            @Override
            public void insertFill(MetaObject metaObject) {
                LocalDateTime now = LocalDateTime.now();
                strictInsertFill(metaObject, "createdAt", LocalDateTime.class, now);
                strictInsertFill(metaObject, "updatedAt", LocalDateTime.class, now);
            }

            @Override
            public void updateFill(MetaObject metaObject) {
                strictUpdateFill(metaObject, "updatedAt", LocalDateTime.class, LocalDateTime.now());
            }
        };
    }
}
