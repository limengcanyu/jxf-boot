package org.asura.mybatisplus.sharding.jdbc.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 分片键换算。规则文件里的 {@code ds_${user_id % 2}} / {@code t_order_${order_id % 2}} 是它的镜像，
 * 这里的断言就是"规则文件没被改动"的回归测试。
 */
class ShardKeysTest {

    @Test
    @DisplayName("userId 是奇数落 ds_1、偶数落 ds_0")
    void databaseFollowsModuloTwo() {
        assertThat(ShardKeys.databaseOf(1L)).isEqualTo("ds_1");
        assertThat(ShardKeys.databaseOf(2L)).isEqualTo("ds_0");
        assertThat(ShardKeys.databaseOf(99L)).isEqualTo("ds_1");
    }

    @Test
    @DisplayName("orderId 是奇数落 t_order_1、偶数落 t_order_0")
    void tableFollowsModuloTwo() {
        assertThat(ShardKeys.tableOf(7L)).isEqualTo("t_order_1");
        assertThat(ShardKeys.tableOf(8L)).isEqualTo("t_order_0");
    }

    @Test
    @DisplayName("负数与 0 一律拒绝：Java 的 % 会给负数返回负数，拼出 ds_-1")
    void rejectsNonPositiveKeys() {
        assertThatThrownBy(() -> ShardKeys.databaseOf(-1L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("分库键");
        assertThatThrownBy(() -> ShardKeys.databaseOf(0L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ShardKeys.tableOf(0L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("分表键");
        assertThatThrownBy(() -> ShardKeys.tableOf(-1L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("分表键");
        assertThatThrownBy(() -> ShardKeys.tableOf(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("null");
    }
}
