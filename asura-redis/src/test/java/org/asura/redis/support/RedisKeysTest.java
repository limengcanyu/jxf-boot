package org.asura.redis.support;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RedisKeysTest {

    @Test
    @DisplayName("key 由前缀和各段用冒号拼接")
    void shouldJoinWithColons() {
        RedisKeys keys = new RedisKeys("asura");

        assertThat(keys.value("order", "O-1001")).isEqualTo("asura:order:O-1001");
        assertThat(keys.nullMarker("order", "O-1001")).isEqualTo("asura:order:O-1001:null");
        assertThat(keys.rebuildLock("order", "O-1001")).isEqualTo("asura:order:O-1001:rebuild-lock");
        assertThat(keys.leaderboard("daily")).isEqualTo("asura:rank:daily");
        assertThat(keys.idempotency("pay-1")).isEqualTo("asura:idem:pay-1");
    }

    @Test
    @DisplayName("前缀首尾冒号会被去掉，避免出现双冒号 key")
    void shouldTrimPrefixColons() {
        RedisKeys keys = new RedisKeys(":asura:");

        assertThat(keys.prefix()).isEqualTo("asura");
        assertThat(keys.value("order", "1")).isEqualTo("asura:order:1");
    }

    @Test
    @DisplayName("前缀或片段为空时直接失败，而不是生成畸形 key")
    void shouldRejectBlankParts() {
        assertThatThrownBy(() -> new RedisKeys("  "))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("前缀不能为空");

        RedisKeys keys = new RedisKeys("asura");
        assertThatThrownBy(() -> keys.value("order", " "))
                .isInstanceOf(IllegalArgumentException.class);
    }
}