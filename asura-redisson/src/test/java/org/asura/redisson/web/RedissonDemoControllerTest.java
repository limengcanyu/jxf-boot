package org.asura.redisson.web;

import org.asura.redisson.cache.RedissonCacheService;
import org.asura.redisson.demo.DemoOrderService;
import org.asura.redisson.executor.DistributedTaskService;
import org.asura.redisson.interfaces.HelloService;
import org.asura.redisson.interfaces.dto.HelloReply;
import org.asura.redisson.lock.DistributedLockService;
import org.asura.redisson.lock.LockAcquisitionException;
import org.asura.redisson.rate.RedissonRateLimiterService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.api.RRemoteService;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Redisson 演示接口的 Web 层切片（不连 Redis）。
 *
 * <p>重点是把分布式语义翻译成 HTTP 语义：抢不到锁是 409、缓存未命中是 404、
 * 限流拒绝是 429，而不是一律 500。另一个容易漏的点是 tryLock 成功分支必须在 finally 里释放锁。
 */
@WebMvcTest(RedissonDemoController.class)
@AutoConfigureMockMvc(addFilters = false)
class RedissonDemoControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private DistributedLockService lockService;

    @MockitoBean
    private DemoOrderService demoOrderService;

    @MockitoBean
    private RedissonCacheService cacheService;

    @MockitoBean
    private RedissonRateLimiterService rateLimiterService;

    @MockitoBean
    private DistributedTaskService taskService;

    @MockitoBean
    private RedissonClient redissonClient;

    @Test
    @DisplayName("注解锁支付：结果包在 result 字段里")
    void pay() throws Exception {
        when(demoOrderService.pay("o-1")).thenReturn("paid o-1 by abcd");

        mvc.perform(post("/redisson/lock/orders/o-1/pay"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("paid o-1 by abcd"));
    }

    @Test
    @DisplayName("手写锁抢到：返回 holdCount，并在 finally 里解锁")
    void tryLockAcquired() throws Exception {
        when(lockService.tryLock(eq("job"), any(Duration.class), any(Duration.class))).thenReturn(true);
        when(lockService.holdCount("job")).thenReturn(1);

        mvc.perform(post("/redisson/lock/try").param("name", "job"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acquired").value(true))
                .andExpect(jsonPath("$.holdCount").value(1));

        verify(lockService).unlock("job");
    }

    @Test
    @DisplayName("手写锁没抢到：409，且不会去解锁（不是自己的锁）")
    void tryLockConflict() throws Exception {
        when(lockService.tryLock(eq("job"), any(Duration.class), any(Duration.class))).thenReturn(false);

        mvc.perform(post("/redisson/lock/try").param("name", "job"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.acquired").value(false));

        verify(lockService, never()).unlock(anyString());
    }

    @Test
    @DisplayName("写缓存返回剩余 TTL")
    void putCache() throws Exception {
        when(cacheService.ttlMillis("c", "k")).thenReturn(60_000L);

        mvc.perform(post("/redisson/cache/c/k").param("value", "v"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ttlMillis").value(60000));

        verify(cacheService).put(eq("c"), eq("k"), eq("v"), eq(Duration.ofSeconds(60)));
    }

    @Test
    @DisplayName("读缓存：命中 200 带值，未命中 404")
    void getCache() throws Exception {
        when(cacheService.get("c", "k", String.class)).thenReturn(Optional.of("v"));
        when(cacheService.ttlMillis("c", "k")).thenReturn(1000L);

        mvc.perform(get("/redisson/cache/c/k"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hit").value(true))
                .andExpect(jsonPath("$.value").value("v"));

        when(cacheService.get("c", "missing", String.class)).thenReturn(Optional.empty());
        mvc.perform(get("/redisson/cache/c/missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.hit").value(false));
    }

    @Test
    @DisplayName("删除缓存返回是否真的删掉了")
    void evictCache() throws Exception {
        when(cacheService.evict("c", "k")).thenReturn(true);

        mvc.perform(delete("/redisson/cache/c/k"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.evicted").value(true));
    }

    @Test
    @DisplayName("限流：允许 200，拒绝 429，body 都是同一份状态")
    void rateLimit() throws Exception {
        when(rateLimiterService.tryAcquire(eq("api"), eq(3L), any(Duration.class)))
                .thenReturn(new RedissonRateLimiterService.RateLimitState("api", true, 2, 3, 10_000))
                .thenReturn(new RedissonRateLimiterService.RateLimitState("api", false, 0, 3, 10_000));

        mvc.perform(get("/redisson/rate-limit").param("name", "api"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed").value(true));

        mvc.perform(get("/redisson/rate-limit").param("name", "api"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.allowed").value(false))
                .andExpect(jsonPath("$.availablePermits").value(0));
    }

    @Test
    @DisplayName("分布式任务：默认区间 1~1000，透传给服务层")
    void submitSum() throws Exception {
        when(taskService.submitSum(1, 1000, Duration.ofSeconds(10)))
                .thenReturn(new DistributedTaskService.TaskResult("t-1", true, 500500L, null));

        mvc.perform(post("/redisson/tasks/sum"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.done").value(true))
                .andExpect(jsonPath("$.result").value(500500));
    }

    @Test
    @DisplayName("远程调用：通过 RedissonClient 拿到代理后透传请求")
    void remoteHello() throws Exception {
        RRemoteService remote = mock(RRemoteService.class, RETURNS_SELF);
        HelloService hello = mock(HelloService.class);
        when(redissonClient.getRemoteService()).thenReturn(remote);
        when(remote.get(HelloService.class)).thenReturn(hello);
        when(hello.hello(any())).thenReturn(new HelloReply("hi asura", "instance-a", Instant.parse("2026-01-01T00:00:00Z")));

        mvc.perform(get("/redisson/remote/hello"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.text").value("hi asura"))
                .andExpect(jsonPath("$.servedBy").value("instance-a"));
    }

    @Test
    @DisplayName("远程 ping：算出往返耗时与时钟偏差")
    void remotePing() throws Exception {
        RRemoteService remote = mock(RRemoteService.class, RETURNS_SELF);
        HelloService hello = mock(HelloService.class);
        when(redissonClient.getRemoteService()).thenReturn(remote);
        when(remote.get(HelloService.class)).thenReturn(hello);
        long now = System.currentTimeMillis();
        when(hello.ping()).thenReturn(now);

        mvc.perform(get("/redisson/remote/ping"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serverTime").value(now))
                // 本地调用往返接近 0，偏差应该是毫秒级的小数，不能是秒级
                .andExpect(jsonPath("$.roundTripMillis").value(org.hamcrest.Matchers.lessThan(1000)))
                // 偏差的公式是 server - (before + after) / 2。只断言往返耗时的话，
                // 把 "+" 改成 "-"、把 "/" 改成 "*" 都照样绿——两种改法算出的都是天文数字
                .andExpect(jsonPath("$.clockSkewMillis").value(org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.greaterThan(-1000),
                        org.hamcrest.Matchers.lessThan(1000))));
    }

    @Test
    @DisplayName("锁获取失败异常 → 409，带锁名")
    void lockFailureBecomes409() throws Exception {
        when(demoOrderService.pay("o-2"))
                .thenThrow(new LockAcquisitionException("demo:pay:o-2", Duration.ofSeconds(2)));

        mvc.perform(post("/redisson/lock/orders/o-2/pay"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.lock").value("demo:pay:o-2"));
    }

    @Test
    @DisplayName("参数非法 → 400 ProblemDetail，不是 500")
    void invalidArgumentBecomes400() throws Exception {
        org.mockito.Mockito.doThrow(new IllegalArgumentException("ttl 必须大于 0"))
                .when(cacheService).put(anyString(), anyString(), any(), any());

        mvc.perform(post("/redisson/cache/c/k").param("value", "v").param("ttlSeconds", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("ttl 必须大于 0"));
    }

    @Test
    @DisplayName("远程调用的 name 超长 → 400，校验在 DTO 里、出口在这个 handler 上")
    void oversizedRemoteNameBecomes400() throws Exception {
        // HelloRequest 的紧凑构造器会拒掉超长 name，但它是在 controller 方法体里抛的，
        // 能不能变成 400 取决于这个类上的 @ExceptionHandler(IllegalArgumentException)。
        // 远程调用这一步根本不该发生——所以 redissonClient 这里不打桩，真调了会 NPE/失败。
        mvc.perform(get("/redisson/remote/hello").param("name", "x".repeat(65)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("name")));
    }
}