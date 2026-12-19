package org.asura.caffeine.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.extern.slf4j.Slf4j;
import org.asura.caffeine.dto.UserDTO;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 原生 Caffeine API 的用法（不经过 Spring Cache 抽象）。
 *
 * 重点是 cache.get(key, loader)：同一个 key 并发未命中时，Caffeine 只放一个线程去加载，
 * 其余线程等它的结果——这就是防止缓存击穿的单飞机制，不需要自己加锁。
 */
@Slf4j
@Service
public class UserCacheService {

    private final Cache<Long, UserDTO> cache;
    private final AtomicLong loads = new AtomicLong();
    private final long latencyMillis;

    public UserCacheService() {
        this(0);
    }

    /** latencyMillis 用来模拟回源耗时，测试里用它把并发窗口撑开 */
    UserCacheService(long latencyMillis) {
        this.latencyMillis = latencyMillis;
        this.cache = Caffeine.newBuilder()
                .maximumSize(1_000)
                .expireAfterWrite(Duration.ofMinutes(5))
                .recordStats()
                .build();
    }

    public UserDTO get(Long userId) {
        return cache.get(userId, this::load);
    }

    public void put(Long userId, UserDTO user) {
        cache.put(userId, user);
    }

    public void remove(Long userId) {
        cache.invalidate(userId);
    }

    public CacheStats stats() {
        return cache.stats();
    }

    public long loadCount() {
        return loads.get();
    }

    public void clear() {
        cache.invalidateAll();
    }

    private UserDTO load(Long userId) {
        loads.incrementAndGet();
        log.debug("回源加载用户 userId={}", userId);
        if (latencyMillis > 0) {
            try {
                Thread.sleep(latencyMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return new UserDTO(userId, "用户_" + userId, 25, "13800138000");
    }
}
