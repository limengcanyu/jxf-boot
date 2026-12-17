package org.asura.redisson.cache;

import org.redisson.api.RMapCache;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 带过期时间的分布式 Map（{@code RMapCache}），适合"一份数据多实例共享 + 每项独立 TTL"的场景，
 * 例如：外部接口返回结果的短期缓存、分布式会话、限时优惠配置。
 *
 * <p>与 Spring Cache 相比，它的优势是<b>单个 key 独立 TTL</b>（不用整块 cache 一起过期），
 * 劣势是没有注解、要自己算 key。</p>
 */
@Service
public class RedissonCacheService {

    private static final String KEY_PREFIX = "asura:cache:";

    private final RedissonClient redissonClient;

    public RedissonCacheService(RedissonClient redissonClient) {
        this.redissonClient = redissonClient;
    }

    public void put(String cacheName, String key, Object value, Duration ttl) {
        if (ttl == null || ttl.isNegative() || ttl.isZero()) {
            throw new IllegalArgumentException("ttl 必须大于 0");
        }
        cache(cacheName).put(key, value, ttl.toMillis(), TimeUnit.MILLISECONDS);
    }

    public <T> Optional<T> get(String cacheName, String key, Class<T> type) {
        Object value = cache(cacheName).get(key);
        return value == null ? Optional.empty() : Optional.of(type.cast(value));
    }

    public boolean evict(String cacheName, String key) {
        return cache(cacheName).remove(key) != null;
    }

    /** 剩余存活毫秒；不存在返回 -2，未设置 TTL 返回 -1。 */
    public long ttlMillis(String cacheName, String key) {
        return cache(cacheName).remainTimeToLive(key);
    }

    /**
     * 读整个 cache。
     *
     * <p><b>生产慎用</b>：{@code RMapCache} 底层是 hash，这里走的是 {@code HGETALL}，
     * 一条命令把全部数据搬回客户端，而 Redis 是单线程——大 cache 上等于把整个实例卡住。
     * 需要遍历就用 {@link #keys} 定位再逐个 {@link #get}，或者改用 SCAN 分批。</p>
     */
    public Map<String, Object> entries(String cacheName) {
        Map<String, Object> all = cache(cacheName).readAllMap();
        return all == null ? Collections.emptyMap() : all;
    }

    /**
     * 列出 cache 里的所有 key。
     *
     * <p>同样是全量读（{@code HKEYS}，O(N)），只在运维排查、小规模数据下用，
     * 不要放进任何按请求触发的路径。</p>
     */
    public Set<String> keys(String cacheName) {
        return cache(cacheName).readAllKeySet();
    }

    private RMapCache<String, Object> cache(String cacheName) {
        if (cacheName == null || cacheName.isBlank()) {
            throw new IllegalArgumentException("cacheName 不能为空");
        }
        return redissonClient.getMapCache(KEY_PREFIX + cacheName);
    }
}