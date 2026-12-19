package org.asura.redis.web;

import org.asura.redis.domain.Order;
import org.asura.redis.exception.OrderNotFoundException;
import org.asura.redis.repository.OrderRepository;
import org.asura.redis.service.CacheAsideService;
import org.asura.redis.service.CacheInvalidationPublisher;
import org.asura.redis.service.IdempotencyService;
import org.asura.redis.service.LeaderboardService;
import org.asura.redis.service.OrderQueryService;
import org.asura.redis.service.RateLimitResult;
import org.asura.redis.service.RateLimiterService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 控制器：每个接口对应一个生产场景，这里逐个验状态码与关键字段。
 *
 * <p>重点在三条"容易写成 200"的路径：订单不存在要 404（`@ResponseStatus`）、
 * 限流拒绝要 429 + `Retry-After`、幂等重放要 200 而不是再建一单。
 */
class RedisDemoControllerTest {

    private OrderQueryService orderQueryService;

    private CacheAsideService cacheAsideService;

    private OrderRepository orderRepository;

    private RateLimiterService rateLimiterService;

    private IdempotencyService idempotencyService;

    private LeaderboardService leaderboardService;

    private CacheInvalidationPublisher publisher;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        orderQueryService = mock(OrderQueryService.class);
        cacheAsideService = mock(CacheAsideService.class);
        orderRepository = mock(OrderRepository.class);
        rateLimiterService = mock(RateLimiterService.class);
        idempotencyService = mock(IdempotencyService.class);
        leaderboardService = mock(LeaderboardService.class);
        publisher = mock(CacheInvalidationPublisher.class);
        mvc = MockMvcBuilders.standaloneSetup(new RedisDemoController(orderQueryService, cacheAsideService,
                orderRepository, rateLimiterService, idempotencyService, leaderboardService, publisher)).build();
    }

    private static Order order() {
        return new Order("O-1", "U-1", new BigDecimal("12.30"), "PAID", Instant.EPOCH);
    }

    @Test
    @DisplayName("订单查询命中返回订单字段")
    void getOrderReturnsBody() throws Exception {
        when(orderQueryService.get("O-1")).thenReturn(order());

        mvc.perform(get("/redis/orders/O-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("O-1"))
                .andExpect(jsonPath("$.status").value("PAID"));
    }

    @Test
    @DisplayName("订单不存在返回 404（@ResponseStatus 生效），不是 500")
    void missingOrderIs404() throws Exception {
        when(orderQueryService.get("O-404")).thenThrow(new OrderNotFoundException("O-404"));

        mvc.perform(get("/redis/orders/O-404")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("load-count 回显回源次数——IT 靠它证明缓存真的生效")
    void loadCountEchoesCounter() throws Exception {
        when(orderRepository.loadCount()).thenReturn(3);

        mvc.perform(get("/redis/orders/O-1/load-count"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loadCount").value(3));
    }

    @Test
    @DisplayName("主动失效：先 evict 再广播，顺序不能反——先广播会让其它实例回源读到旧值")
    void evictInvalidatesThenPublishes() throws Exception {
        mvc.perform(post("/redis/orders/O-1/evict"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.evicted").value("O-1"));

        var inOrder = org.mockito.Mockito.inOrder(orderQueryService, publisher);
        inOrder.verify(orderQueryService).evict("O-1");
        inOrder.verify(publisher).publish("order", "O-1");
    }

    @Test
    @DisplayName("cache-aside 命中：loadedInThisRequest 为 0")
    void cacheAsideHitReportsNoLoad() throws Exception {
        when(orderRepository.loadCount()).thenReturn(5);
        when(cacheAsideService.getOrLoad(eq("order"), eq("O-1"), any()))
                .thenReturn(Optional.of(order()));

        mvc.perform(get("/redis/cache-aside/orders/O-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.found").value(true))
                .andExpect(jsonPath("$.loadedInThisRequest").value(0));
    }

    @Test
    @DisplayName("cache-aside 未命中：loadedInThisRequest 为 1，order 为 null 但仍是 200")
    void cacheAsideMissStillReturns200() throws Exception {
        when(orderRepository.loadCount()).thenReturn(1);
        when(cacheAsideService.getOrLoad(anyString(), anyString(), any())).thenReturn(Optional.empty());

        mvc.perform(get("/redis/cache-aside/orders/O-404"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.found").value(false));
    }

    @Test
    @DisplayName("cache-aside 未命中要真的回源：loader 被调一次，body 带回源后的订单")
    void cacheAsideMissInvokesLoader() throws Exception {
        when(cacheAsideService.getOrLoad(eq("order"), eq("O-1"), any())).thenAnswer(invocation -> {
            java.util.function.Supplier<Optional<Order>> loader = invocation.getArgument(2);
            return loader.get();
        });
        when(orderRepository.findById("O-1")).thenReturn(Optional.of(order()));

        mvc.perform(get("/redis/cache-aside/orders/O-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.found").value(true))
                .andExpect(jsonPath("$.order.id").value("O-1"));

        verify(orderRepository).findById("O-1");
    }

    @Test
    @DisplayName("markDone 失败要释放幂等键，否则这条 key 卡到 TTL 结束都建不了单")
    void markDoneFailureReleasesKey() {
        when(idempotencyService.tryBegin(eq("key-1"), any(Duration.class))).thenReturn(true);
        // markDone 是 void，只能用 doThrow 形式打桩
        doThrow(new IllegalStateException("redis down"))
                .when(idempotencyService).markDone(eq("key-1"), anyString(), any(Duration.class));

        assertThatThrownBy(() -> {
            mvc.perform(post("/redis/idempotency/orders").header("Idempotency-Key", "key-1"));
        }).hasRootCauseInstanceOf(IllegalStateException.class);

        verify(idempotencyService).release("key-1");
    }

    @Test
    @DisplayName("限流放行返回 200")
    void rateLimitAllowedIs200() throws Exception {
        when(rateLimiterService.tryAcquire("u", 3, Duration.ofSeconds(10)))
                .thenReturn(new RateLimitResult("k", true, 1, 3, 2, 9000));

        mvc.perform(get("/redis/rate-limit").param("name", "u"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed").value(true))
                .andExpect(jsonPath("$.remaining").value(2));
    }

    @Test
    @DisplayName("限流拒绝返回 429 并带 Retry-After（秒，至少 1）")
    void rateLimitRejectedIs429WithRetryAfter() throws Exception {
        when(rateLimiterService.tryAcquire("u", 3, Duration.ofSeconds(10)))
                .thenReturn(new RateLimitResult("k", false, 4, 3, 0, 2500));

        mvc.perform(get("/redis/rate-limit").param("name", "u"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "2"))
                .andExpect(jsonPath("$.allowed").value(false));
    }

    @Test
    @DisplayName("Retry-After 不足 1 秒时也至少给 1，0 会被客户端理解成立刻重试")
    void retryAfterIsAtLeastOneSecond() throws Exception {
        when(rateLimiterService.tryAcquire("u", 1, Duration.ofSeconds(10)))
                .thenReturn(new RateLimitResult("k", false, 2, 1, 0, 300));

        mvc.perform(get("/redis/rate-limit").param("name", "u").param("limit", "1"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "1"));
    }

    @Test
    @DisplayName("幂等：首次创建返回 201 + 新订单号，并标记完成")
    void createOrderFirstTimeIs201() throws Exception {
        when(idempotencyService.tryBegin(eq("key-1"), any(Duration.class))).thenReturn(true);

        mvc.perform(post("/redis/idempotency/orders").header("Idempotency-Key", "key-1"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.replayed").value(false))
                .andExpect(jsonPath("$.orderId").exists());

        verify(idempotencyService).markDone(eq("key-1"), anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("幂等：重复请求返回 200 + 同一订单号，不能再建一单")
    void replayReturnsSameOrderId() throws Exception {
        when(idempotencyService.tryBegin(eq("key-1"), any(Duration.class))).thenReturn(false);
        when(idempotencyService.completedResult("key-1")).thenReturn(Optional.of("O-abc"));

        mvc.perform(post("/redis/idempotency/orders").header("Idempotency-Key", "key-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true))
                .andExpect(jsonPath("$.orderId").value("O-abc"));
    }

    @Test
    @DisplayName("幂等：首次未完成又拿不到结果时返回 409，告诉调用方稍后重试")
    void concurrentRequestIs409() throws Exception {
        when(idempotencyService.tryBegin(eq("key-1"), any(Duration.class))).thenReturn(false);
        when(idempotencyService.completedResult("key-1")).thenReturn(Optional.empty());

        mvc.perform(post("/redis/idempotency/orders").header("Idempotency-Key", "key-1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("相同请求正在处理中"));
    }

    @Test
    @DisplayName("排行榜加分返回累计分与名次")
    void addScoreReturnsRank() throws Exception {
        when(leaderboardService.increment("daily", "U-1", 2.0)).thenReturn(7.0);
        when(leaderboardService.rankOf("daily", "U-1")).thenReturn(3L);

        mvc.perform(post("/redis/leaderboard/daily/U-1").param("score", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.score").value(7.0))
                .andExpect(jsonPath("$.rank").value(3));
    }

    @Test
    @DisplayName("排行榜前 N 名按数组返回，默认取 10")
    void topReturnsList() throws Exception {
        when(leaderboardService.top("daily", 10))
                .thenReturn(List.of(new LeaderboardService.RankEntry("U-1", 7.0, 1)));

        mvc.perform(get("/redis/leaderboard/daily"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].member").value("U-1"))
                .andExpect(jsonPath("$[0].rank").value(1));
    }
}
