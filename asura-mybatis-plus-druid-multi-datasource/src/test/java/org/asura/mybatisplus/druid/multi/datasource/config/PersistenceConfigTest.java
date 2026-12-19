package org.asura.mybatisplus.druid.multi.datasource.config;

import java.util.List;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.BlockAttackInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.InnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 拦截器顺序不能乱：分页在内、乐观锁与防全表更新在外；方言必须显式指定 MySQL。
 */
class PersistenceConfigTest {

    @Test
    @DisplayName("三个内部拦截器按分页 → 乐观锁 → 防攻击注册")
    void interceptorOrder() {
        MybatisPlusInterceptor interceptor = new PersistenceConfig().mybatisPlusInterceptor();

        List<InnerInterceptor> inner = interceptor.getInterceptors();
        assertThat(inner).hasSize(3);
        assertThat(inner.get(0)).isInstanceOf(PaginationInnerInterceptor.class);
        assertThat(inner.get(1)).isInstanceOf(OptimisticLockerInnerInterceptor.class);
        assertThat(inner.get(2)).isInstanceOf(BlockAttackInnerInterceptor.class);
    }

    @Test
    @DisplayName("分页方言显式指定 MySQL，不依赖自动探测（多数据源下探测只会拿默认库）")
    void paginationDialectIsMysql() {
        MybatisPlusInterceptor interceptor = new PersistenceConfig().mybatisPlusInterceptor();

        PaginationInnerInterceptor pagination = (PaginationInnerInterceptor) interceptor.getInterceptors().get(0);
        assertThat(pagination.getDbType()).isEqualTo(DbType.MYSQL);
    }

}