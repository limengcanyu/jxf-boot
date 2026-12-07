package org.asura.redis.service;

import org.asura.redis.domain.Order;
import org.asura.redis.repository.OrderRepository;
import org.asura.redis.service.exception.OrderNotFoundException;
import org.asura.redis.support.RedisKeys;
import org.asura.test.container.AbstractRedisIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 验证 {@code @Cacheable} + RedisCacheManager 的真实行为（连 Redis 容器，所属 *IT）。
 */
@SpringBootTest
class OrderCacheIT extends AbstractRedisIntegrationTest {

    @Autowired
    private OrderQueryService orderQueryService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CacheManager cacheManager;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private RedisKeys keys;

    @BeforeEach
    void setUp() {
        cacheManager.getCache("order").clear();
        stringRedisTemplate.delete(keys.value("order", "O-1001"));
        orderRepository.resetLoadCount();
    }

    @Test
    @DisplayName("第二次读取命中缓存，不再回源")
    void shouldHitCacheOnSecondRead() {
        Order first = orderQueryService.get("O-1001");
        Order second = orderQueryService.get("O-1001");

        assertThat(first.id()).isEqualTo("O-1001");
        assertThat(second.amount()).isEqualByComparingTo("128.00");
        assertThat(orderRepository.loadCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("缓存 TTL 来自 asura.redis.caches.order")
    void shouldApplyPerCacheTtl() {
        orderQueryService.get("O-1001");

        String cacheKey = keys.prefix() + ":cache:order::O-1001";
        Long ttlSeconds = stringRedisTemplate.getExpire(cacheKey);
        assertThat(ttlSeconds).isNotNull();
        assertThat(Duration.ofSeconds(ttlSeconds)).isBetween(Duration.ofMinutes(9), Duration.ofMinutes(10));
    }

    @Test
    @DisplayName("evict 之后重新回源")
    void shouldReloadAfterEviction() {
        orderQueryService.get("O-1001");
        orderQueryService.evict("O-1001");
        orderQueryService.get("O-1001");

        assertThat(orderRepository.loadCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("查不到的订单抛异常且不缓存空值")
    void shouldThrowWhenOrderMissing() {
        assertThatThrownBy(() -> orderQueryService.get("O-404"))
                .isInstanceOf(OrderNotFoundException.class);

        // 注解缓存不会缓存异常，第二次仍会回源
        assertThatThrownBy(() -> orderQueryService.get("O-404"))
                .isInstanceOf(OrderNotFoundException.class);
        assertThat(orderRepository.loadCount()).isEqualTo(2);
        assertThat(cacheManager.getCache("order").get("O-404")).isNull();
    }
}