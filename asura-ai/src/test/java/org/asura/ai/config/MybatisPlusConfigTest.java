package org.asura.ai.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 分页插件必须真的注册进拦截器链。
 *
 * <p>没有它 {@code selectPage} 就是把整表查出来塞进 {@code Page}：不报错、{@code total} 恒为 0、
 * {@code LIMIT} 永远不出现。这类"没装上"的问题单测里最容易漏，因为它不会红——
 * 所以这里直接把拦截器链拆开看类型与方言。
 */
class MybatisPlusConfigTest {

    @Test
    @DisplayName("拦截器链里要有分页插件，方言必须是 MySQL")
    void registersMysqlPagination() {
        MybatisPlusInterceptor interceptor = new MybatisPlusConfig().mybatisPlusInterceptor();

        assertThat(interceptor.getInterceptors())
                .hasAtLeastOneElementOfType(PaginationInnerInterceptor.class);

        PaginationInnerInterceptor pagination = interceptor.getInterceptors().stream()
                .filter(PaginationInnerInterceptor.class::isInstance)
                .map(PaginationInnerInterceptor.class::cast)
                .findFirst()
                .orElseThrow();
        assertThat(pagination.getDbType())
                .as("方言写错会生成错误的分页 SQL（比如给 MySQL 拼 OFFSET ... ROWS）")
                .isEqualTo(DbType.MYSQL);
    }
}