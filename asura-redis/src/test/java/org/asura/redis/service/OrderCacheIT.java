package org.asura.redis.service;

import org.asura.redis.domain.Order;
import org.asura.redis.repository.OrderRepository;
import org.asura.redis.exception.OrderNotFoundException;
import org.asura.redis.RedisKeys;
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
        // 防回归：Spring Data Redis 4.2 的缓存写入默认异步，RedisConfig 用 immediateWrites(true)
        // 关掉了。这个开关一旦被误删，清空就会晚一拍，后续 loadCount 断言会偶发"少回源一次"，
        // 看起来像业务逻辑错。这里当场验证，把问题钉在配置改动上。
        assertThat(stringRedisTemplate.keys(keys.prefix() + ":cache:order::*"))
                .as("缓存清空后仍有残留，检查 RedisConfig 的 immediateWrites 是否被去掉")
                .isEmpty();
        stringRedisTemplate.delete(keys.value("order", "O-1001"));
        orderRepository.resetLoadCount();
    }

    @Test
    @DisplayName("第二次读取命中缓存，不再回源")
    void shouldHitCacheOnSecondRead() {
        Order first = orderQueryService.get("O-1001");
        // 先把"缓存确实写进去了"钉住：写失败会被 errorHandler 吞掉，
        // 只看 loadCount 的话会表现成"三次回源"，看不出是哪一步坏的。
        assertThat(cacheManager.getCache("order").get("O-1001"))
                .as("第一次读取没有把结果写进缓存")
                .isNotNull();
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
        // 同上：evict 失败同样会被吞成"第二轮还命中"，先确认缓存真的被删掉了。
        assertThat(cacheManager.getCache("order").get("O-1001"))
                .as("evict 之后缓存条目还在")
                .isNull();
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