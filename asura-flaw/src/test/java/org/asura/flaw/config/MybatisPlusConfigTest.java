package org.asura.flaw.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.BlockAttackInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.IllegalSQLInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import net.sf.jsqlparser.expression.StringValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * MyBatis-Plus 插件装配。
 *
 * <p>这个类里有一半的插件是"写好但没挂"（多租户、非法 SQL 检查、全表更新拦截），
 * 装配一旦写错不会报错，只会静默地不生效——所以"挂了哪两个、没挂哪三个"要单独钉住。
 */
class MybatisPlusConfigTest {

    private final MybatisPlusConfig config = new MybatisPlusConfig();

    @Test
    @DisplayName("主拦截器只挂分页与乐观锁，租户/非法SQL/全表更新都留在外面")
    void onlyPaginationAndOptimisticLockerAreRegistered() {
        MybatisPlusInterceptor interceptor = config.mybatisPlusInterceptor();

        assertThat(interceptor.getInterceptors())
                .hasSize(2)
                .hasAtLeastOneElementOfType(PaginationInnerInterceptor.class)
                .hasAtLeastOneElementOfType(OptimisticLockerInnerInterceptor.class)
                .noneMatch(i -> i instanceof TenantLineInnerInterceptor)
                .noneMatch(i -> i instanceof IllegalSQLInnerInterceptor)
                .noneMatch(i -> i instanceof BlockAttackInnerInterceptor);
    }

    @Test
    @DisplayName("分页插件按 MySQL 方言")
    void paginationUsesMySqlDialect() {
        PaginationInnerInterceptor pagination = config.paginationInnerInterceptor();

        assertThat(pagination.getDbType()).isEqualTo(DbType.MYSQL);
    }

    @Test
    @DisplayName("租户处理器：租户列是 tenant_id，租户值写死 tenant_000001，且不忽略任何表")
    void tenantHandlerDescribesTenant() {
        TenantLineInnerInterceptor tenant = config.tenantLineInnerInterceptor();

        assertThat(tenant.getTenantLineHandler().getTenantIdColumn()).isEqualTo("tenant_id");
        assertThat(tenant.getTenantLineHandler().getTenantId())
                .isInstanceOf(StringValue.class)
                .extracting(v -> ((StringValue) v).getValue())
                .isEqualTo("tenant_000001");
        assertThat(tenant.getTenantLineHandler().ignoreTable("example_table")).isFalse();
    }

    @Test
    @DisplayName("另外三个插件能被单独创建（注释掉的装配也能一键打开）")
    void standaloneInterceptorsAreConstructible() {
        assertThat(config.optimisticLockerInnerInterceptor()).isNotNull();
        assertThat(config.illegalSQLInnerInterceptor()).isNotNull();
        assertThat(config.blockAttackInnerInterceptor()).isNotNull();
    }
}