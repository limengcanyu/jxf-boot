package org.asura.shardingsphere.config;

import java.util.List;

import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.BlockAttackInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.InnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PersistenceConfigTest {

    @Test
    void paginationRunsBeforeBlockAttack() {
        MybatisPlusInterceptor interceptor = new PersistenceConfig().mybatisPlusInterceptor();

        List<InnerInterceptor> inner = interceptor.getInterceptors();
        assertThat(inner).hasSize(2);
        assertThat(inner.get(0)).isInstanceOf(PaginationInnerInterceptor.class);
        assertThat(inner.get(1)).isInstanceOf(BlockAttackInnerInterceptor.class);
    }

    @Test
    void paginationDialectIsExplicitMysql() {
        PaginationInnerInterceptor pagination = (PaginationInnerInterceptor)
                new PersistenceConfig().mybatisPlusInterceptor().getInterceptors().get(0);

        assertThat(pagination.getDbType()).isEqualTo(com.baomidou.mybatisplus.annotation.DbType.MYSQL);
    }
}
