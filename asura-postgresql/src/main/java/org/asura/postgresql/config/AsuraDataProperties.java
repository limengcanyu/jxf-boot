package org.asura.postgresql.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * 数据层可调参数。
 *
 * <p>带 {@code @Validated} 才会在绑定时做校验：配置写错应当在启动期失败，而不是等第一个请求。</p>
 *
 * @param pageMaxLimit     单页最大条数，超过直接截断，防止 {@code size=999999} 打满内存
 * @param defaultTenantId  请求未带租户头时使用的默认租户
 */
@Validated
@ConfigurationProperties(prefix = "asura.data")
public record AsuraDataProperties(
        /*
         * 它同时是 MyBatis-Plus 的 maxLimit 和 service 里 size 的上界：配成 0 会让每页条数夹成 0，
         * 分页永远返回空列表，且不会有任何报错。
         */
        @Min(value = 1, message = "asura.data.page-max-limit 至少为 1")
        @DefaultValue("100") long pageMaxLimit,

        /* 默认租户会直接写进 tenant_id 列并参与 SQL 条件，空串等于关掉租户隔离。 */
        @NotBlank(message = "asura.data.default-tenant-id 不能为空")
        @DefaultValue("tenant_000000") String defaultTenantId) {
}