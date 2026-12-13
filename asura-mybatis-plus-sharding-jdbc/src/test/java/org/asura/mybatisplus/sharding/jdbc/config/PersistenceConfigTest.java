package org.asura.mybatisplus.sharding.jdbc.config;

import java.util.List;

import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.BlockAttackInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.InnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PersistenceConfigTest {

    @Test
    void registersPaginationBeforeTheFullTableGuard() {
        MybatisPlusInterceptor interceptor = new PersistenceConfig().mybatisPlusInterceptor();

        List<InnerInterceptor> inner = interceptor.getInterceptors();
        // 顺序有意义：分片层要先把分页改写成各物理表的 limit，攻击面拦截才有机会拒绝无 where 的全表写
        assertThat(inner).hasSize(2);
        assertThat(inner.get(0)).isInstanceOf(PaginationInnerInterceptor.class);
        assertThat(inner.get(1)).isInstanceOf(BlockAttackInnerInterceptor.class);
        assertThat(((PaginationInnerInterceptor) inner.get(0)).getDbType().getDb()).isEqualTo("mysql");
    }
}