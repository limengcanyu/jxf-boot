package org.asura.redis.service;

import org.asura.redis.domain.Order;
import org.asura.redis.repository.OrderRepository;
import org.asura.redis.support.RedisKeys;
import org.asura.test.container.AbstractRedisIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * cache-aside 的三个核心行为：命中、空值标记防穿透、互斥重建防击穿。
 */
@SpringBootTest
class CacheAsideIT extends AbstractRedisIntegrationTest {

    private static final String NAMESPACE = "aside";

    @Autowired
    private CacheAsideService cacheAsideService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private RedisTemplate<String, Object> redisTemplate;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private RedisKeys keys;

    @BeforeEach
    void setUp() {
        for (String id : List.of("O-1001", "O-1002", "O-404")) {
            stringRedisTemplate.delete(keys.value(NAMESPACE, id));
            stringRedisTemplate.delete(keys.nullMarker(NAMESPACE, id));
            stringRedisTemplate.delete(keys.rebuildLock(NAMESPACE, id));
        }
        orderRepository.resetLoadCount();
    }

    @Test
    @DisplayName("未命中回源并写缓存，第二次直接命中")
    void shouldLoadThenHit() {
        Optional<Order> first = cacheAsideService.getOrLoad(NAMESPACE, "O-1001",
                () -> orderRepository.findById("O-1001"));
        int loadsAfterFirst = orderRepository.loadCount();
        Optional<Order> second = cacheAsideService.getOrLoad(NAMESPACE, "O-1001",
                () -> orderRepository.findById("O-1001"));

        assertThat(first).isPresent();
        assertThat(second).isPresent();
        assertThat(loadsAfterFirst).isEqualTo(1);
        assertThat(orderRepository.loadCount()).isEqualTo(1);
        assertThat(stringRedisTemplate.getExpire(keys.value(NAMESPACE, "O-1001"))).isPositive();
    }

    @Test
    @DisplayName("查不到的数据写入空值标记，后续请求不再回源")
    void shouldCacheNullMarker() {
        Optional<Order> first = cacheAsideService.getOrLoad(NAMESPACE, "O-404",
                () -> orderRepository.findById("O-404"));
        int loadsAfterFirst = orderRepository.loadCount();
        Optional<Order> second = cacheAsideService.getOrLoad(NAMESPACE, "O-404",
                () -> orderRepository.findById("O-404"));

        assertThat(first).isEmpty();
        assertThat(second).isEmpty();
        assertThat(loadsAfterFirst).isEqualTo(1);
        assertThat(orderRepository.loadCount()).isEqualTo(1);
        assertThat(stringRedisTemplate.hasKey(keys.nullMarker(NAMESPACE, "O-404"))).isTrue();
        // 空值标记的 TTL 明显短于正常缓存
        assertThat(stringRedisTemplate.getExpire(keys.nullMarker(NAMESPACE, "O-404"))).isBetween(1L, 60L);
    }

    @Test
    @DisplayName("并发读同一个缺失 key 时只回源一次（互斥重建）")
    void shouldLoadOnlyOnceUnderConcurrency() throws Exception {
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger loaderCalls = new AtomicInteger();
        List<Future<Optional<Order>>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await(2, TimeUnit.SECONDS);
                    return cacheAsideService.getOrLoad(NAMESPACE, "O-1002", () -> {
                        loaderCalls.incrementAndGet();
                        return orderRepository.findById("O-1002");
                    });
                }));
            }
            start.countDown();
            for (Future<Optional<Order>> future : futures) {
                assertThat(future.get(5, TimeUnit.SECONDS)).isPresent();
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(loaderCalls.get()).isEqualTo(1);
        assertThat(redisTemplate.hasKey(keys.value(NAMESPACE, "O-1002"))).isTrue();
    }

    @Test
    @DisplayName("evict 同时清掉值与空值标记")
    void shouldEvictBothKeys() {
        cacheAsideService.getOrLoad(NAMESPACE, "O-404", () -> orderRepository.findById("O-404"));
        cacheAsideService.evict(NAMESPACE, "O-404");

        assertThat(stringRedisTemplate.hasKey(keys.nullMarker(NAMESPACE, "O-404"))).isFalse();
        assertThat(redisTemplate.hasKey(keys.value(NAMESPACE, "O-404"))).isFalse();
    }
}