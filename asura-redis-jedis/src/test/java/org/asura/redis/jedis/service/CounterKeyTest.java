package org.asura.redis.jedis.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * key 前缀的纯单元测试。
 *
 * <p>前缀看着是琐碎约定，但它决定了"能不能一条 {@code DEL asura:counter:*} 清干净"、
 * 以及不同业务之间会不会串 key。写死断言，改前缀时测试会红。
 */
class CounterKeyTest {

    @Test
    @DisplayName("计数器 key 带统一前缀")
    void counterKeyHasPrefix() {
        assertEquals("asura:counter:login", CounterService.key("login"));
    }

    @Test
    @DisplayName("限流 key 与计数器 key 不冲突")
    void limitKeyIsUnderSamePrefixButDistinct() {
        String counter = CounterService.key("api");
        String limit = CounterService.key("limit:api");

        assertEquals("asura:counter:limit:api", limit);
        assertEquals(false, counter.equals(limit));
    }

    @Test
    @DisplayName("缓存 key 前缀与计数器分开")
    void cacheKeyHasOwnPrefix() {
        assertEquals("asura:cache:user:1", CacheService.key("user:1"));
    }

    @Test
    @DisplayName("两层前缀不会互相覆盖")
    void prefixesAreNotOverlapping() {
        // asura:cache: 不能是 asura:counter: 的前缀，否则按 pattern 清理时会误删
        assertEquals(false, CacheService.KEY_PREFIX.startsWith(CounterService.KEY_PREFIX));
        assertEquals(false, CounterService.KEY_PREFIX.startsWith(CacheService.KEY_PREFIX));
    }
}
