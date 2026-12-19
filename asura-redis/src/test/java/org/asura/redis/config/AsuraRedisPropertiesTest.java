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
    @DisplayName("前缀为 null 也算非法配置，不能拼出 \"null:order:1\" 这种 key")
    void nullPrefixFails() {
        AsuraRedisProperties properties = new AsuraRedisProperties();
        properties.setKeyPrefix(null);

        assertThatThrownBy(properties::normalizedKeyPrefix)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("key-prefix");
    }

    @Test
    @DisplayName("前缀含空格同样拒绝：两个应用会拼出看起来一样、实际不同的 key")
    void prefixWithSpaceFails() {
        AsuraRedisProperties properties = new AsuraRedisProperties();
        properties.setKeyPrefix("asura dev");

        assertThatThrownBy(properties::normalizedKeyPrefix)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("key-prefix");
    }

    @Test
    @DisplayName("TTL 类配置小于 1 毫秒直接拒绝：截断成 0 会让缓存立刻过期或 SET PX 0 报错")
    void rejectsNonPositiveTtls() {
        AsuraRedisProperties properties = new AsuraRedisProperties();

        assertThatThrownBy(() -> properties.setDefaultTtl(Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("default-ttl");
        assertThatThrownBy(() -> properties.setDefaultTtl(Duration.ofNanos(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> properties.setNullMarkerTtl(Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("null-marker-ttl");
        assertThatThrownBy(() -> properties.setRebuildLockTtl(Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("rebuild-lock-ttl");
        assertThatThrownBy(() -> properties.setDefaultTtl(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("default-ttl");

        // 原值不能被非法赋值污染
        assertThat(properties.getDefaultTtl()).isEqualTo(Duration.ofMinutes(30));
    }

    @Test
    @DisplayName("单条 cache 的 TTL 也要校验：order: 0s 会让这个 cache 永远不命中")
    void rejectsNonPositivePerCacheTtl() {
        AsuraRedisProperties properties = new AsuraRedisProperties();

        assertThatThrownBy(() -> properties.setCaches(Map.of("order", Duration.ZERO)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("asura.redis.caches.order");
    }

    @Test
    @DisplayName("等待时长允许为 0（立刻回源），但不接受 null 与负数")
    void rebuildWaitTimeoutRules() {
        AsuraRedisProperties properties = new AsuraRedisProperties();

        properties.setRebuildWaitTimeout(Duration.ZERO);
        assertThat(properties.getRebuildWaitTimeout()).isZero();

        assertThatThrownBy(() -> properties.setRebuildWaitTimeout(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> properties.setRebuildWaitTimeout(Duration.ofMillis(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("广播频道为空白拒绝：监听会挂在没人发布的话题上")
    void blankChannelFails() {
        AsuraRedisProperties properties = new AsuraRedisProperties();

        assertThatThrownBy(() -> properties.setInvalidationChannel("  "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("invalidation-channel");
        assertThatThrownBy(() -> properties.setInvalidationChannel(null))
                .isInstanceOf(IllegalArgumentException.class);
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
