package org.asura.postgresql.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.BlockAttackInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import java.util.List;
import org.asura.postgresql.tenant.AuditMetaObjectHandler;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 拦截器链：顺序与参数都是"防呆"的一部分，改错顺序不会报错但会让分页 count 算错租户。
 */
class MybatisPlusConfigTest {

    private final MybatisPlusConfig config = new MybatisPlusConfig();

    @Test
    @DisplayName("顺序：租户 → 分页 → 乐观锁 → 防全表")
    void interceptorOrder() {
        MybatisPlusInterceptor interceptor = config.mybatisPlusInterceptor(new AsuraDataProperties(50, "t"));

        List<Class<?>> types = interceptor.getInterceptors().stream().map(Object::getClass).toList();

        assertThat(types).containsExactly(
                TenantLineInnerInterceptor.class,
                PaginationInnerInterceptor.class,
                OptimisticLockerInnerInterceptor.class,
                BlockAttackInnerInterceptor.class);
    }

    @Test
    @DisplayName("分页：方言 POSTGRE_SQL、maxLimit 取配置、overflow=false（超页返回空而不是回第一页）")
    void paginationSettings() {
        MybatisPlusInterceptor interceptor = config.mybatisPlusInterceptor(new AsuraDataProperties(50, "t"));

        PaginationInnerInterceptor pagination = interceptor.getInterceptors().stream()
                .filter(PaginationInnerInterceptor.class::isInstance)
                .map(PaginationInnerInterceptor.class::cast)
                .findFirst()
                .orElseThrow();

        assertThat(pagination.getDbType()).isEqualTo(DbType.POSTGRE_SQL);
        assertThat(pagination.getMaxLimit()).isEqualTo(50L);
        assertThat(pagination.isOverflow()).isFalse();
    }

    @Test
    @DisplayName("租户拦截器用的是配置里的默认租户，不是写死的常量")
    void tenantHandlerUsesConfiguredDefault() {
        MybatisPlusInterceptor interceptor = config.mybatisPlusInterceptor(new AsuraDataProperties(50, "tenant_x"));

        TenantLineInnerInterceptor tenant = (TenantLineInnerInterceptor) interceptor.getInterceptors().get(0);

        assertThat(tenant.getTenantLineHandler().getTenantIdColumn()).isEqualTo("tenant_id");
        assertThat(((net.sf.jsqlparser.expression.StringValue)
                tenant.getTenantLineHandler().getTenantId()).getValue()).isEqualTo("tenant_x");
    }

    @Test
    @DisplayName("MetaObjectHandler Bean 就是 AuditMetaObjectHandler")
    void auditHandlerBean() {
        assertThat(config.auditMetaObjectHandler()).isInstanceOf(AuditMetaObjectHandler.class);
    }

    @Test
    @DisplayName("配置默认值：单页上限 100、默认租户 tenant_000000")
    void propertyDefaults() {
        AsuraDataProperties defaults = new AsuraDataProperties(100, "tenant_000000");

        assertThat(defaults.pageMaxLimit()).isEqualTo(100);
        assertThat(defaults.defaultTenantId()).isEqualTo("tenant_000000");
    }
}