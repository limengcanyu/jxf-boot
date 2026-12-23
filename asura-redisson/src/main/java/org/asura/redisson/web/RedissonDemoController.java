package org.asura.redisson.web;

import org.asura.redisson.cache.RedissonCacheService;
import org.asura.redisson.demo.DemoOrderService;
import org.asura.redisson.executor.DistributedTaskService;
import org.asura.redisson.interfaces.HelloService;
import org.asura.redisson.interfaces.dto.HelloReply;
import org.asura.redisson.interfaces.dto.HelloRequest;
import org.asura.redisson.lock.DistributedLockService;
import org.asura.redisson.lock.LockAcquisitionException;
import org.asura.redisson.rate.RedissonRateLimiterService;
import org.redisson.api.RedissonClient;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

/**
 * Redisson 各能力的 HTTP 入口，方便用 curl 直接观察分布式语义。
 */
@RestController
@RequestMapping("/redisson")
public class RedissonDemoController {

    private final DistributedLockService lockService;
    private final DemoOrderService demoOrderService;
    private final RedissonCacheService cacheService;
    private final RedissonRateLimiterService rateLimiterService;
    private final DistributedTaskService taskService;
    private final RedissonClient redissonClient;

    public RedissonDemoController(DistributedLockService lockService,
                                  DemoOrderService demoOrderService,
                                  RedissonCacheService cacheService,
                                  RedissonRateLimiterService rateLimiterService,
                                  DistributedTaskService taskService,
                                  RedissonClient redissonClient) {
        this.lockService = lockService;
        this.demoOrderService = demoOrderService;
        this.cacheService = cacheService;
        this.rateLimiterService = rateLimiterService;
        this.taskService = taskService;
        this.redissonClient = redissonClient;
    }

    /** 注解锁：同一订单串行，不同订单并行。 */
    @PostMapping("/lock/orders/{orderId}/pay")
    public Map<String, Object> pay(@PathVariable String orderId) {
        return Map.of("result", demoOrderService.pay(orderId));
    }

    /** 手写锁：拿不到立即返回 409，用来演示"抢占式"任务。 */
    @PostMapping("/lock/try")
    public ResponseEntity<Map<String, Object>> tryLock(@RequestParam String name,
                                                       @RequestParam(defaultValue = "0") long waitMillis) {
        boolean locked = lockService.tryLock(name, Duration.ofMillis(waitMillis), Duration.ofSeconds(-1));
        if (!locked) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("lock", name, "acquired", false));
        }
        try {
            return ResponseEntity.ok(Map.of("lock", name, "acquired", true,
                    "holdCount", lockService.holdCount(name)));
        } finally {
            lockService.unlock(name);
        }
    }

    @PostMapping("/cache/{cacheName}/{key}")
    public Map<String, Object> put(@PathVariable String cacheName, @PathVariable String key,
                                   @RequestParam String value,
                                   @RequestParam(defaultValue = "60") long ttlSeconds) {
        cacheService.put(cacheName, key, value, Duration.ofSeconds(ttlSeconds));
        return Map.of("cache", cacheName, "key", key, "ttlMillis", cacheService.ttlMillis(cacheName, key));
    }

    @GetMapping("/cache/{cacheName}/{key}")
    public ResponseEntity<Map<String, Object>> get(@PathVariable String cacheName, @PathVariable String key) {
        Optional<String> value = cacheService.get(cacheName, key, String.class);
        if (value.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("hit", false));
        }
        return ResponseEntity.ok(Map.of("hit", true, "value", value.get(),
                "ttlMillis", cacheService.ttlMillis(cacheName, key)));
    }

    @DeleteMapping("/cache/{cacheName}/{key}")
    public Map<String, Object> evict(@PathVariable String cacheName, @PathVariable String key) {
        return Map.of("evicted", cacheService.evict(cacheName, key));
    }

    @GetMapping("/rate-limit")
    public ResponseEntity<RedissonRateLimiterService.RateLimitState> rateLimit(
            @RequestParam String name,
            @RequestParam(defaultValue = "3") long permits,
            @RequestParam(defaultValue = "10") long windowSeconds) {
        RedissonRateLimiterService.RateLimitState state =
                rateLimiterService.tryAcquire(name, permits, Duration.ofSeconds(windowSeconds));
        if (!state.allowed()) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(state);
        }
        return ResponseEntity.ok(state);
    }

    /** 分布式任务：提交到 Redis，由任意 worker 执行。 */
    @PostMapping("/tasks/sum")
    public DistributedTaskService.TaskResult sum(@RequestParam(defaultValue = "1") long from,
                                                 @RequestParam(defaultValue = "1000") long to) {
        return taskService.submitSum(from, to, Duration.ofSeconds(10));
    }

    /** 远程服务：通过 Redis 调用注册了 HelloService 的实例。 */
    @GetMapping("/remote/hello")
    public HelloReply remoteHello(@RequestParam(defaultValue = "asura") String name,
                                  @RequestParam(defaultValue = "1") int repeat) {
        // 先构造再取代理：Java 从左到右求值，写成 remoteService().hello(new HelloRequest(..))
        // 会先碰一次 RedissonClient，参数非法时也白拿了一遍代理
        HelloRequest request = new HelloRequest(name, repeat);
        return remoteService().hello(request);
    }

    /** 远程服务的存活探测：返回服务端时刻与客户端时刻，差值是两端时钟偏差的粗估。 */
    @GetMapping("/remote/ping")
    public Map<String, Object> remotePing() {
        long before = System.currentTimeMillis();
        long server = remoteService().ping();
        long after = System.currentTimeMillis();
        return Map.of("serverTime", server,
                "clientTime", after,
                "roundTripMillis", after - before,
                "clockSkewMillis", server - (before + after) / 2);
    }

    private HelloService remoteService() {
        return redissonClient.getRemoteService().get(HelloService.class);
    }

    /** 契约参数在 DTO 紧凑构造器里校验，越界应当回 400 而不是让异常穿过框架变 500。 */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> handleInvalidArgument(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage()));
    }

    @ExceptionHandler(LockAcquisitionException.class)
    public ResponseEntity<Map<String, Object>> handleLockFailure(LockAcquisitionException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("error", e.getMessage(), "lock", e.getLockName()));
    }
}