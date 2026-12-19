package org.asura.redis.web;

import org.asura.redis.domain.Order;
import org.asura.redis.repository.OrderRepository;
import org.asura.redis.service.CacheAsideService;
import org.asura.redis.service.CacheInvalidationPublisher;
import org.asura.redis.service.IdempotencyService;
import org.asura.redis.service.LeaderboardService;
import org.asura.redis.service.OrderQueryService;
import org.asura.redis.service.RateLimitResult;
import org.asura.redis.service.RateLimiterService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Redis 常见用法入口。每个接口对应一个生产场景，配合 README 的 curl 直接体验。
 */
@RestController
@RequestMapping("/redis")
public class RedisDemoController {

    private final OrderQueryService orderQueryService;
    private final CacheAsideService cacheAsideService;
    private final OrderRepository orderRepository;
    private final RateLimiterService rateLimiterService;
    private final IdempotencyService idempotencyService;
    private final LeaderboardService leaderboardService;
    private final CacheInvalidationPublisher invalidationPublisher;

    public RedisDemoController(OrderQueryService orderQueryService,
                               CacheAsideService cacheAsideService,
                               OrderRepository orderRepository,
                               RateLimiterService rateLimiterService,
                               IdempotencyService idempotencyService,
                               LeaderboardService leaderboardService,
                               CacheInvalidationPublisher invalidationPublisher) {
        this.orderQueryService = orderQueryService;
        this.cacheAsideService = cacheAsideService;
        this.orderRepository = orderRepository;
        this.rateLimiterService = rateLimiterService;
        this.idempotencyService = idempotencyService;
        this.leaderboardService = leaderboardService;
        this.invalidationPublisher = invalidationPublisher;
    }

    /** 注解缓存：连续调用两次，第二次不会回源（看 load-count 不变）。 */
    @GetMapping("/orders/{id}")
    public Order getOrder(@PathVariable String id) {
        return orderQueryService.get(id);
    }

    @GetMapping("/orders/{id}/load-count")
    public Map<String, Object> loadCount(@PathVariable String id) {
        return Map.of("id", id, "loadCount", orderRepository.loadCount());
    }

    /** 主动失效并广播给所有实例。 */
    @PostMapping("/orders/{id}/evict")
    public ResponseEntity<Map<String, Object>> evict(@PathVariable String id) {
        orderQueryService.evict(id);
        invalidationPublisher.publish("order", id);
        return ResponseEntity.ok(Map.of("evicted", id));
    }

    /** 手写 cache-aside：不存在的订单会被写入空值标记，后续请求不再回源。 */
    @GetMapping("/cache-aside/orders/{id}")
    public Map<String, Object> cacheAside(@PathVariable String id) {
        int before = orderRepository.loadCount();
        Optional<Order> order = cacheAsideService.getOrLoad("order", id,
                () -> orderRepository.findById(id));
        // Map.of 不接受 null：查不到时 "order" 为 null 会直接抛 NPE，把 404 语义变成 500
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("found", order.isPresent());
        body.put("order", order.orElse(null));
        body.put("loadedInThisRequest", orderRepository.loadCount() - before);
        body.put("loadCount", orderRepository.loadCount());
        return body;
    }

    /** 固定窗口限流：同一 name 超出 limit 返回 429 + Retry-After。 */
    @GetMapping("/rate-limit")
    public ResponseEntity<RateLimitResult> rateLimit(
            @RequestParam String name,
            @RequestParam(defaultValue = "3") int limit,
            @RequestParam(defaultValue = "10") long windowSeconds) {
        RateLimitResult result = rateLimiterService.tryAcquire(name, limit, Duration.ofSeconds(windowSeconds));
        if (!result.allowed()) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header("Retry-After", String.valueOf(Math.max(1, result.retryAfterMillis() / 1000)))
                    .body(result);
        }
        return ResponseEntity.ok(result);
    }

    /** 幂等下单：同一个 Idempotency-Key 第一次 201，重放返回 200 + 同一订单号。 */
    @PostMapping("/idempotency/orders")
    public ResponseEntity<Map<String, Object>> createOrder(
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        Duration ttl = Duration.ofMinutes(5);
        if (!idempotencyService.tryBegin(idempotencyKey, ttl)) {
            Optional<String> done = idempotencyService.completedResult(idempotencyKey);
            if (done.isPresent()) {
                return ResponseEntity.ok(Map.of("replayed", true, "orderId", done.get()));
            }
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("replayed", false, "message", "相同请求正在处理中"));
        }
        try {
            String orderId = "O-" + UUID.randomUUID().toString().substring(0, 8);
            idempotencyService.markDone(idempotencyKey, orderId, ttl);
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(Map.of("replayed", false, "orderId", orderId));
        } catch (RuntimeException e) {
            idempotencyService.release(idempotencyKey);
            throw e;
        }
    }

    @PostMapping("/leaderboard/{board}/{member}")
    public Map<String, Object> addScore(@PathVariable String board,
                                        @PathVariable String member,
                                        @RequestParam(defaultValue = "1") double score) {
        double total = leaderboardService.increment(board, member, score);
        return Map.of("member", member, "score", total, "rank", leaderboardService.rankOf(board, member));
    }

    @GetMapping("/leaderboard/{board}")
    public List<LeaderboardService.RankEntry> top(@PathVariable String board,
                                                  @RequestParam(defaultValue = "10") int topN) {
        return leaderboardService.top(board, topN);
    }
}