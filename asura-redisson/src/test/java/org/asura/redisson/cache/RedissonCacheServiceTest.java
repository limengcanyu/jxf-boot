package org.asura.redisson.cache;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.api.RMapCache;
import org.redisson.api.RedissonClient;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 带独立 TTL 的分布式 Map。
 *
 * <p>这层的价值全在"参数校验 + key 前缀"：前缀写错会让两个业务共用一个缓存，
 * TTL 允许 0 或负数则 Redis 会立刻过期或直接报错，都得在入口拦住。
 */
class RedissonCacheServiceTest {

    private final RedissonClient redissonClient = mock(RedissonClient.class);

    @SuppressWarnings("unchecked")
    private final RMapCache<String, Object> mapCache = mock(RMapCache.class);

    private final RedissonCacheService service = new RedissonCacheService(redissonClient);

    private void stubCache(String name) {
        when(redissonClient.<String, Object>getMapCache("asura:cache:" + name)).thenReturn(mapCache);
    }

    @Test
    @DisplayName("put 用毫秒 TTL 写入，且 key 带统一前缀")
    void putWritesWithTtl() {
        stubCache("conf");

        service.put("conf", "k", "v", Duration.ofSeconds(30));

        verify(mapCache).put("k", "v", 30_000L, java.util.concurrent.TimeUnit.MILLISECONDS);
        verify(redissonClient).<String, Object>getMapCache("asura:cache:conf");
    }

    @Test
    @DisplayName("ttl 为 null / 0 / 负数都拒绝，不能写进 Redis")
    void putRejectsBadTtl() {
        assertThatThrownBy(() -> service.put("conf", "k", "v", null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("ttl");
        assertThatThrownBy(() -> service.put("conf", "k", "v", Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.put("conf", "k", "v", Duration.ofMillis(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("cacheName 为 null / 空白时所有方法都拒绝")
    void rejectsBlankCacheName() {
        assertThatThrownBy(() -> service.put(" ", "k", "v", Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("cacheName");
        assertThatThrownBy(() -> service.get(null, "k", String.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.keys("")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("get 命中返回值，未命中返回 empty")
    void getHitAndMiss() {
        stubCache("conf");
        when(mapCache.get("hit")).thenReturn("v");
        when(mapCache.get("miss")).thenReturn(null);

        Optional<String> hit = service.get("conf", "hit", String.class);
        Optional<String> miss = service.get("conf", "miss", String.class);

        assertThat(hit).contains("v");
        assertThat(miss).isEmpty();
    }

    @Test
    @DisplayName("get 类型不符直接抛 ClassCastException，不返回脏数据")
    void getTypeMismatchFailsFast() {
        stubCache("conf");
        when(mapCache.get("k")).thenReturn(123);

        assertThatThrownBy(() -> service.get("conf", "k", String.class))
                .isInstanceOf(ClassCastException.class);
    }

    @Test
    @DisplayName("evict 以是否真的删掉一项作为返回值")
    void evictReportsWhetherRemoved() {
        stubCache("conf");
        when(mapCache.remove("gone")).thenReturn("old");
        when(mapCache.remove("absent")).thenReturn(null);

        assertThat(service.evict("conf", "gone")).isTrue();
        assertThat(service.evict("conf", "absent")).isFalse();
    }

    @Test
    @DisplayName("ttlMillis 直接透传 Redisson 的 -1/-2 语义")
    void ttlMillisPassThrough() {
        stubCache("conf");
        when(mapCache.remainTimeToLive("a")).thenReturn(5_000L);
        when(mapCache.remainTimeToLive("b")).thenReturn(-1L);
        when(mapCache.remainTimeToLive("c")).thenReturn(-2L);

        assertThat(service.ttlMillis("conf", "a")).isEqualTo(5_000L);
        assertThat(service.ttlMillis("conf", "b")).isEqualTo(-1L);
        assertThat(service.ttlMillis("conf", "c")).isEqualTo(-2L);
    }

    @Test
    @DisplayName("entries 在 Redisson 返回 null 时给空 Map 而不是 null")
    void entriesNullSafety() {
        stubCache("conf");
        when(mapCache.readAllMap()).thenReturn(null);

        assertThat(service.entries("conf")).isEmpty();
    }

    @Test
    @DisplayName("entries 与 keys 正常返回内容")
    void entriesAndKeys() {
        stubCache("conf");
        when(mapCache.readAllMap()).thenReturn(Map.of("a", 1));
        when(mapCache.readAllKeySet()).thenReturn(java.util.Set.of("a"));

        assertThat(service.entries("conf")).containsEntry("a", 1);
        assertThat(service.keys("conf")).containsExactly("a");
    }
}