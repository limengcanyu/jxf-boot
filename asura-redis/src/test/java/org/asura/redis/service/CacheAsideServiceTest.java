package org.asura.redis.service;

import org.asura.redis.RedisKeys;
import org.asura.redis.config.AsuraRedisProperties;
import org.asura.redis.domain.Order;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 手写 cache-aside 的六个分支。
 *
 * <p>这个类是"缓存三兄弟"（穿透、击穿、一致性）的实现处，分支多且互相纠缠；
 * 在真 Redis 上跑一遍只能验证主路径，剩下的失败与竞争分支必须在 mock 下逐个走。
 */
class CacheAsideServiceTest {

    private static final Order ORDER = new Order("O-1", "U-1", new BigDecimal("1.00"), "PAID", Instant.EPOCH);

    private StringRedisTemplate stringTemplate;

    private RedisTemplate<String, Object> template;

    private ValueOperations<String, Object> valueOps;

    private ValueOperations<String, String> stringValueOps;

    private AsuraRedisProperties properties;

    private CacheAsideService service;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        stringTemplate = mock(StringRedisTemplate.class);
        template = mock(RedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        stringValueOps = mock(ValueOperations.class);
        when(template.opsForValue()).thenReturn(valueOps);
        when(stringTemplate.opsForValue()).thenReturn(stringValueOps);
        properties = new AsuraRedisProperties();
        service = new CacheAsideService(stringTemplate, template, new RedisKeys("asura"), properties);
    }

    @Test
    @DisplayName("命中空值标记时直接返回 empty，不再回源（防穿透的全部价值就在这行）")
    void nullMarkerShortCircuits() {
        when(stringTemplate.hasKey("asura:order:O-1:null")).thenReturn(true);
        AtomicInteger loads = new AtomicInteger();

        Optional<Order> result = service.getOrLoad("order", "O-1", () -> {
            loads.incrementAndGet();
            return Optional.of(ORDER);
        });

        assertThat(result).isEmpty();
        assertThat(loads).hasValue(0);
    }

    @Test
    @DisplayName("缓存命中时直接返回，不拿锁不回源")
    void cacheHitSkipsLoader() {
        when(stringTemplate.hasKey("asura:order:O-1:null")).thenReturn(false);
        when(valueOps.get("asura:order:O-1")).thenReturn(ORDER);
        AtomicInteger loads = new AtomicInteger();

        Optional<Order> result = service.getOrLoad("order", "O-1", () -> {
            loads.incrementAndGet();
            return Optional.of(ORDER);
        });

        assertThat(result).contains(ORDER);
        assertThat(loads).hasValue(0);
        verify(stringValueOps, never()).setIfAbsent(anyString(), anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("未命中且拿到锁：回源后写缓存，最后释放锁")
    void loadsAndCachesWhenLockAcquired() {
        when(stringTemplate.hasKey("asura:order:O-1:null")).thenReturn(false);
        when(valueOps.get("asura:order:O-1")).thenReturn(null);
        when(stringValueOps.setIfAbsent("asura:order:O-1:rebuild-lock", "1", properties.getRebuildLockTtl()))
                .thenReturn(true);

        Optional<Order> result = service.getOrLoad("order", "O-1", () -> Optional.of(ORDER));

        assertThat(result).contains(ORDER);
        ArgumentCaptor<Object> cached = ArgumentCaptor.forClass(Object.class);
        verify(valueOps).set(eq("asura:order:O-1"), cached.capture(), eq(properties.getDefaultTtl()));
        assertThat(cached.getValue()).isEqualTo(ORDER);
        verify(stringTemplate).delete("asura:order:O-1:rebuild-lock");
    }

    @Test
    @DisplayName("回源为空时写空值标记，TTL 用短的那个（60 秒），不是默认 30 分钟")
    void writesNullMarkerWithShortTtl() {
        when(stringTemplate.hasKey("asura:order:O-404:null")).thenReturn(false);
        when(valueOps.get("asura:order:O-404")).thenReturn(null);
        when(stringValueOps.setIfAbsent("asura:order:O-404:rebuild-lock", "1", properties.getRebuildLockTtl()))
                .thenReturn(true);

        Optional<Order> result = service.getOrLoad("order", "O-404", Optional::empty);

        assertThat(result).isEmpty();
        verify(stringValueOps).set("asura:order:O-404:null", "1", properties.getNullMarkerTtl());
        verify(valueOps, never()).set(anyString(), any(), any(Duration.class));
        verify(stringTemplate).delete("asura:order:O-404:rebuild-lock");
    }

    @Test
    @DisplayName("锁被别人拿着：等待期间缓存出现就复用，不重复回源")
    void waitsForOtherThreadRebuild() {
        when(stringTemplate.hasKey("asura:order:O-1:null")).thenReturn(false);
        // 第一次读不到（别的线程在重建），轮询第二次读到
        when(valueOps.get("asura:order:O-1")).thenReturn(null, ORDER);
        when(stringValueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(false);
        AtomicInteger loads = new AtomicInteger();

        Optional<Order> result = service.getOrLoad("order", "O-1", () -> {
            loads.incrementAndGet();
            return Optional.of(ORDER);
        });

        assertThat(result).contains(ORDER);
        assertThat(loads).hasValue(0);
    }

    @Test
    @DisplayName("等待期间别人写了空值标记：返回 empty，也不回源")
    void waitsAndSeesNullMarker() {
        when(stringTemplate.hasKey("asura:order:O-1:null")).thenReturn(false, true);
        when(valueOps.get("asura:order:O-1")).thenReturn(null);
        when(stringValueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(false);
        AtomicInteger loads = new AtomicInteger();

        Optional<Order> result = service.getOrLoad("order", "O-1", () -> {
            loads.incrementAndGet();
            return Optional.of(ORDER);
        });

        assertThat(result).isEmpty();
        assertThat(loads).hasValue(0);
    }

    @Test
    @DisplayName("等不到重建（超时）时降级为直接回源，不能让请求一直挂着")
    void fallsBackToLoaderOnTimeout() {
        // 30ms > 轮询 20ms：保证至少真正 sleep 一次再超时，而不是一进来就跳过循环
        properties.setRebuildWaitTimeout(Duration.ofMillis(30));
        when(stringTemplate.hasKey("asura:order:O-1:null")).thenReturn(false);
        when(valueOps.get("asura:order:O-1")).thenReturn(null);
        when(stringValueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(false);

        Optional<Order> result = service.getOrLoad("order", "O-1", () -> Optional.of(ORDER));

        assertThat(result).contains(ORDER);
    }

    @Test
    @DisplayName("等待被中断：也走降级回源，且保留中断标记")
    void interruptedWaitFallsBack() {
        when(stringTemplate.hasKey("asura:order:O-1:null")).thenReturn(false);
        when(valueOps.get("asura:order:O-1")).thenAnswer(invocation -> {
            // 第一次读不到并打断自己，让下一步的 sleep 立刻抛 InterruptedException
            if (Thread.currentThread().isInterrupted()) {
                return null;
            }
            Thread.currentThread().interrupt();
            return null;
        });
        when(stringValueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(false);

        Optional<Order> result = service.getOrLoad("order", "O-1", () -> Optional.of(ORDER));

        assertThat(result).contains(ORDER);
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        Thread.interrupted();
    }

    @Test
    @DisplayName("拿到锁后双检：别人已经写好缓存就直接用，不重复回源")
    void doubleCheckAfterLock() {
        when(stringTemplate.hasKey("asura:order:O-1:null")).thenReturn(false);
        when(valueOps.get("asura:order:O-1")).thenReturn(null, ORDER);
        when(stringValueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
        AtomicInteger loads = new AtomicInteger();

        Optional<Order> result = service.getOrLoad("order", "O-1", () -> {
            loads.incrementAndGet();
            return Optional.of(ORDER);
        });

        assertThat(result).contains(ORDER);
        assertThat(loads).hasValue(0);
        verify(stringTemplate).delete("asura:order:O-1:rebuild-lock");
    }

    @Test
    @DisplayName("拿到锁后发现别人已写空值标记：直接 empty")
    void doubleCheckFindsNullMarker() {
        when(stringTemplate.hasKey("asura:order:O-1:null")).thenReturn(false, true);
        when(valueOps.get("asura:order:O-1")).thenReturn(null);
        when(stringValueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
        AtomicInteger loads = new AtomicInteger();

        Optional<Order> result = service.getOrLoad("order", "O-1", () -> {
            loads.incrementAndGet();
            return Optional.of(ORDER);
        });

        assertThat(result).isEmpty();
        assertThat(loads).hasValue(0);
    }

    @Test
    @DisplayName("evict 同时清业务值与空值标记——只清一个会让空值残留到 TTL 结束")
    void evictClearsValueAndMarker() {
        service.evict("order", "O-1");

        verify(stringTemplate).delete("asura:order:O-1");
        verify(stringTemplate).delete("asura:order:O-1:null");
    }
}
