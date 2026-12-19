package org.asura.redisson.cache;

import org.asura.test.container.AbstractRedisIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class RedissonCacheIT extends AbstractRedisIntegrationTest {

    @Autowired
    private RedissonCacheService cacheService;

    @Test
    @DisplayName("写入后可读，TTL 生效，删除后读不到")
    void shouldStoreWithTtl() {
        String cacheName = "it-" + UUID.randomUUID();

        cacheService.put(cacheName, "k1", "v1", Duration.ofSeconds(30));

        Optional<String> value = cacheService.get(cacheName, "k1", String.class);
        assertThat(value).contains("v1");
        assertThat(cacheService.ttlMillis(cacheName, "k1")).isBetween(1L, 30_000L);

        assertThat(cacheService.evict(cacheName, "k1")).isTrue();
        assertThat(cacheService.get(cacheName, "k1", String.class)).isEmpty();
        assertThat(cacheService.ttlMillis(cacheName, "k1")).isEqualTo(-2L);
    }

    @Test
    @DisplayName("同一 cache 下多个 key 各自独立过期")
    void shouldKeepIndependentTtlPerKey() {
        String cacheName = "it-" + UUID.randomUUID();

        cacheService.put(cacheName, "short", "a", Duration.ofSeconds(5));
        cacheService.put(cacheName, "long", "b", Duration.ofSeconds(60));

        assertThat(cacheService.ttlMillis(cacheName, "short")).isLessThan(10_000L);
        assertThat(cacheService.ttlMillis(cacheName, "long")).isGreaterThan(30_000L);
        assertThat(cacheService.keys(cacheName)).containsExactlyInAnyOrder("short", "long");
    }

    @Test
    @DisplayName("非正数 TTL 直接拒绝，避免写出永不过期的缓存")
    void shouldRejectInvalidTtl() {
        assertThatThrownBy(() -> cacheService.put("c", "k", "v", Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> cacheService.put("c", "k", "v", Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}