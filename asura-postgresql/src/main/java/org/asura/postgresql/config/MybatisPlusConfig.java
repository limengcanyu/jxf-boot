package org.asura.postgresql.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.BlockAttackInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import org.asura.postgresql.support.AuditMetaObjectHandler;
import org.asura.postgresql.support.AsuraTenantLineHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus 拦截器链。
 *
 * <p>顺序很重要：多租户必须在分页之前（分页要基于加过租户条件的 SQL 做 count），
 * 防全表攻击放最后。</p>
 */
@Configuration
public class MybatisPlusConfig {

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor(AsuraDataProperties properties) {
        PaginationInnerInterceptor pagination = new PaginationInnerInterceptor(DbType.POSTGRE_SQL);
        // 硬上限：前端传 size=100000 也不会真的查 10 万行
        pagination.setMaxLimit(properties.pageMaxLimit());
        // 页码超出总页数时返回空列表，而不是回到第一页（默认行为容易让人误判）
        pagination.setOverflow(false);

        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new TenantLineInnerInterceptor(
                new AsuraTenantLineHandler(properties.defaultTenantId())));
        interceptor.addInnerInterceptor(pagination);
        interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        // 拦截没有 where 条件的 update/delete，避免一次误操作清空整表
        interceptor.addInnerInterceptor(new BlockAttackInnerInterceptor());
        return interceptor;
    }

    /** 自动填充租户与审计时间，见 {@link AuditMetaObjectHandler}。 */
    @Bean
    public MetaObjectHandler auditMetaObjectHandler() {
        return new AuditMetaObjectHandler();
    }
}