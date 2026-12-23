package org.asura.redis.jedis.controller;

import org.asura.redis.jedis.dto.CacheEntry;
import org.asura.redis.jedis.exception.CacheMissException;
import org.asura.redis.jedis.service.CacheService;
import org.asura.redis.jedis.service.CounterService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 计数、限流与缓存的演示接口。
 *
 * <p>原模块的 controller 上 {@code @RestController} 被注释掉了，路由一个都不存在，
 * 注释里的示例地址还写着 8080。这里把所有路径显式写出来。
 */
@RestController
@RequestMapping("/redis")
public class RedisController {

    /** 限流默认阈值：同一 name 每 10 秒最多 3 次。 */
    private static final int DEFAULT_LIMIT = 3;

    private static final Duration DEFAULT_WINDOW = Duration.ofSeconds(10);

    private final CounterService counterService;

    private final CacheService cacheService;

    public RedisController(CounterService counterService, CacheService cacheService) {
        this.counterService = counterService;
        this.cacheService = cacheService;
    }

    /** 计数器自增一次。 */
    @GetMapping("/counter/{name}")
    public Map<String, Object> increment(@PathVariable String name,
                                         @RequestParam(defaultValue = "60") long ttlSeconds) {
        long current = counterService.increment(name, Duration.ofSeconds(ttlSeconds));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("value", current);
        body.put("ttlSeconds", counterService.ttl(name).toSeconds());
        return body;
    }

    /** 清掉一个计数器。 */
    @PostMapping("/counter/{name}/reset")
    public void reset(@PathVariable String name) {
        counterService.reset(name);
    }

    /**
     * 限流演示：放行返回 200，超出阈值返回 429。
     *
     * @param name  被限流对象名
     * @param limit 窗口内允许次数，默认 3
     */
    @GetMapping("/limit/{name}")
    public ResponseEntity<Map<String, Object>> limit(@PathVariable String name,
                                                     @RequestParam(defaultValue = "3") int limit) {
        boolean allowed = counterService.tryAcquire(name, limit, DEFAULT_WINDOW);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("allowed", allowed);
        body.put("limit", limit);
        body.put("windowSeconds", DEFAULT_WINDOW.toSeconds());
        return allowed ? ResponseEntity.ok(body) : ResponseEntity.status(429).body(body);
    }

    /**
     * 写缓存。
     *
     * <p>{@code ttlSeconds} 必须显式拦住 &le; 0：负数交给 Redis 会得到
     * {@code ERR invalid expire time}，被翻译成 500"服务故障"；0 会被 Spring Data Redis
     * 当成"不设过期"，接口回 200 而缓存永久驻留——两种都不是调用方想要的。
     */
    @PostMapping("/cache/{key}")
    public void put(@PathVariable String key, @RequestBody CacheEntry entry) {
        if (entry.ttlSeconds() <= 0) {
            throw new IllegalArgumentException("ttlSeconds 必须是正整数，收到 " + entry.ttlSeconds());
        }
        cacheService.put(key, entry.value(), Duration.ofSeconds(entry.ttlSeconds()));
    }

    /** 读缓存，未命中返回 404（带 ProblemDetail 信封，不再是零字节）。 */
    @GetMapping("/cache/{key}")
    public Object get(@PathVariable String key) {
        return cacheService.get(key).orElseThrow(() -> new CacheMissException(key));
    }

    /** 删缓存。 */
    @DeleteMapping("/cache/{key}")
    public Map<String, Object> evict(@PathVariable String key) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("key", key);
        body.put("deleted", cacheService.evict(key));
        return body;
    }
}
