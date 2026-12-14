package org.asura.redis.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AsuraRedisPropertiesTest {

    @Test
    @DisplayName("默认值：前缀 asura、TTL 30 分钟、空值标记 60 秒、锁 5 秒、等待 500ms")
    void defaults() {
        AsuraRedisProperties properties = new AsuraRedisProperties();

        assertThat(properties.getKeyPrefix()).isEqualTo("asura");
        assertThat(properties.getDefaultTtl()).isEqualTo(Duration.ofMinutes(30));
        assertThat(properties.getNullMarkerTtl()).isEqualTo(Duration.ofSeconds(60));
        assertThat(properties.getRebuildLockTtl()).isEqualTo(Duration.ofSeconds(5));
        assertThat(properties.getRebuildWaitTimeout()).isEqualTo(Duration.ofMillis(500));
        assertThat(properties.getInvalidationChannel()).isEqualTo("asura:cache:invalidate");
        assertThat(properties.getCaches()).isEmpty();
    }

    @Test
    @DisplayName("前缀规范化：去空白、去首尾冒号")
    void normalizesPrefix() {
        AsuraRedisProperties properties = new AsuraRedisProperties();
        properties.setKeyPrefix("  ::asura:  ");

        assertThat(properties.normalizedKeyPrefix()).isEqualTo("asura");
    }

    @Test
    @DisplayName("前缀为空白时启动即失败，不留到第一次写 Redis 才报错")
    void blankPrefixFails() {
        AsuraRedisProperties properties = new AsuraRedisProperties();
        properties.setKeyPrefix(" : ");

        assertThatThrownBy(properties::normalizedKeyPrefix)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("key-prefix");
    }

    @Test
    @DisplayName("setCaches(null) 退化成空表，而不是留下 null 让遍历时 NPE")
    void nullCachesBecomeEmpty() {
        AsuraRedisProperties properties = new AsuraRedisProperties();
        properties.setCaches(null);

        assertThat(properties.getCaches()).isNotNull().isEmpty();
    }

    @Test
    @DisplayName("setter 全部生效（配置绑定靠它们）")
    void settersApply() {
        AsuraRedisProperties properties = new AsuraRedisProperties();
        properties.setDefaultTtl(Duration.ofSeconds(1));
        properties.setNullMarkerTtl(Duration.ofSeconds(2));
        properties.setRebuildLockTtl(Duration.ofSeconds(3));
        properties.setRebuildWaitTimeout(Duration.ofSeconds(4));
        properties.setInvalidationChannel("chan");
        properties.setCaches(Map.of("order", Duration.ofMinutes(1)));

        assertThat(properties.getDefaultTtl()).isEqualTo(Duration.ofSeconds(1));
        assertThat(properties.getNullMarkerTtl()).isEqualTo(Duration.ofSeconds(2));
        assertThat(properties.getRebuildLockTtl()).isEqualTo(Duration.ofSeconds(3));
        assertThat(properties.getRebuildWaitTimeout()).isEqualTo(Duration.ofSeconds(4));
        assertThat(properties.getInvalidationChannel()).isEqualTo("chan");
        assertThat(properties.getCaches()).containsEntry("order", Duration.ofMinutes(1));
    }
}
