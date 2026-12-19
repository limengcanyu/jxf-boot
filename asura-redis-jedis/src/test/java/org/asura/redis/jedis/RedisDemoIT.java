package org.asura.redis.jedis;

import org.asura.redis.jedis.dto.CacheEntry;
import org.asura.redis.jedis.service.CacheService;
import org.asura.redis.jedis.service.CounterService;
import org.asura.test.container.AbstractRedisIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 计数、限流与缓存的行为测试，跑在真 Redis 上（Testcontainers `redis:7-alpine`）。
 *
 * <p>为什么必须是真 Redis：Lua 脚本、TTL、JSON 序列化这三件事在 mock 里都验证不了——
 * mock 能证明"调用了 execute"，但证明不了"脚本语法正确"和"过期时间真的设上了"。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class RedisDemoIT extends AbstractRedisIntegrationTest {

    @Autowired
    private CounterService counterService;

    @Autowired
    private CacheService cacheService;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private RedisTemplate<String, Object> redisTemplate;

    @BeforeEach
    void cleanUp() {
        Set<String> keys = stringRedisTemplate.keys("asura:*");
        if (keys != null && !keys.isEmpty()) {
            stringRedisTemplate.delete(keys);
        }
    }

    @Test
    @DisplayName("自增从 1 开始，连续调用递增")
    void incrementStartsAtOne() {
        assertEquals(1, counterService.increment("hits", Duration.ofMinutes(1)));
        assertEquals(2, counterService.increment("hits", Duration.ofMinutes(1)));
        assertEquals(2, counterService.current("hits"));
    }

    @Test
    @DisplayName("第一次自增就设上过期时间，后续自增不重置 TTL")
    void ttlIsSetOnFirstIncrementOnly() {
        counterService.increment("window", Duration.ofSeconds(60));
        Duration first = counterService.ttl("window");
        assertTrue(first.toSeconds() > 0 && first.toSeconds() <= 60, "首次写入后应有 TTL，实际 " + first);

        counterService.increment("window", Duration.ofSeconds(60));
        assertTrue(counterService.ttl("window").toSeconds() > 0, "第二次自增不能把 TTL 抹掉");
    }

    @Test
    @DisplayName("限流：窗口内前 3 次放行，第 4 次拒绝")
    void fixedWindowLimitAllowsUpToLimit() {
        for (int i = 0; i < 3; i++) {
            assertTrue(counterService.tryAcquire("api:/order", 3, Duration.ofSeconds(10)), "第 " + (i + 1) + " 次应放行");
        }
        assertFalse(counterService.tryAcquire("api:/order", 3, Duration.ofSeconds(10)), "第 4 次应被拒");
    }

    @Test
    @DisplayName("计数器 key 带前缀，能被 pattern 批量清掉")
    void keyIsPrefixed() {
        counterService.increment("prefix-check", Duration.ofMinutes(1));

        assertTrue(Boolean.TRUE.equals(stringRedisTemplate.hasKey("asura:counter:prefix-check")));
        assertEquals(1, counterService.increment("other", Duration.ofMinutes(1)));

        Set<String> keys = stringRedisTemplate.keys("asura:counter:*");
        assertEquals(2, keys == null ? 0 : keys.size());
    }

    @Test
    @DisplayName("reset 之后计数从 1 重新开始")
    void resetClearsCounter() {
        counterService.increment("reset-me", Duration.ofMinutes(1));
        counterService.increment("reset-me", Duration.ofMinutes(1));

        counterService.reset("reset-me");

        assertEquals(0, counterService.current("reset-me"));
        assertEquals(1, counterService.increment("reset-me", Duration.ofMinutes(1)));
    }

    @Test
    @DisplayName("缓存对象往返后类型不丢")
    void cacheRoundTripsObjectType() {
        cacheService.put("entry:1", new CacheEntry("hello", 30), Duration.ofMinutes(1));

        Optional<Object> loaded = cacheService.get("entry:1");

        assertTrue(loaded.isPresent());
        CacheEntry entry = assertInstanceOf(CacheEntry.class, loaded.get(), "JSON 里带了类型信息，反序列化应还原成原类型");
        assertEquals("hello", entry.value());
        assertEquals(30, entry.ttlSeconds());
    }

    @Test
    @DisplayName("缓存写入带过期时间")
    void cacheSetsTtl() {
        cacheService.put("ttl-check", "v", Duration.ofSeconds(30));

        Long ttl = stringRedisTemplate.getExpire("asura:cache:ttl-check");
        assertTrue(ttl != null && ttl > 0 && ttl <= 30, "应有 TTL，实际 " + ttl);
    }

    @Test
    @DisplayName("删掉之后读不到")
    void evictRemovesKey() {
        cacheService.put("gone", "v", Duration.ofMinutes(1));
        assertTrue(cacheService.evict("gone"));
        assertTrue(cacheService.get("gone").isEmpty());
        assertFalse(cacheService.evict("gone"), "第二次删除应返回 false");
    }

    @Test
    @DisplayName("两个模板共用连接但序列化不同，同一个 key 混用会读到 JSON 原文")
    void templatesUseDifferentSerialization() {
        redisTemplate.opsForValue().set("asura:cache:mixed", "v");

        // RedisTemplate 走 JSON 序列化器，落库的是带引号的 "v"；
        // StringRedisTemplate 按裸字符串读，拿到的就是带引号的内容。
        // 生产中"用 A 写、用 B 读"是经典事故，这里把差异钉成断言。
        assertEquals("\"v\"", stringRedisTemplate.opsForValue().get("asura:cache:mixed"));
        assertEquals("v", redisTemplate.opsForValue().get("asura:cache:mixed"));
    }
}
