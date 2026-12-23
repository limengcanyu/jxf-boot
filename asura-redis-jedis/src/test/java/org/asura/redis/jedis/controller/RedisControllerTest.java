package org.asura.redis.jedis.controller;

import org.asura.redis.jedis.service.CacheService;
import org.asura.redis.jedis.service.CounterService;
import org.asura.redis.jedis.web.ApiExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Duration;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP 层的单元测试：只验状态码、字段名与参数绑定，Redis 用 mock 顶替。
 *
 * <p>这里不启动 Spring 容器（`MockMvcBuilders.standaloneSetup`）：控制器没有过滤器、
 * 没有异常处理分支，起全上下文只是把 3 秒的启动时间换成一个更慢的同一份断言。
 */
class RedisControllerTest {

    private CounterService counterService;

    private CacheService cacheService;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        counterService = mock(CounterService.class);
        cacheService = mock(CacheService.class);
        mvc = MockMvcBuilders.standaloneSetup(new RedisController(counterService, cacheService))
                // standaloneSetup 不会自动装配 @RestControllerAdvice，必须手动挂上，
                // 否则 400 走 Spring 默认错误页，断言拿不到 detail/field
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("自增接口返回 name/value/ttlSeconds，TTL 以秒为单位回显")
    void incrementReturnsValueAndTtl() throws Exception {
        when(counterService.increment("login", Duration.ofSeconds(60))).thenReturn(3L);
        when(counterService.ttl("login")).thenReturn(Duration.ofSeconds(42));

        mvc.perform(get("/redis/counter/login"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("login"))
                .andExpect(jsonPath("$.value").value(3))
                .andExpect(jsonPath("$.ttlSeconds").value(42));
    }

    @Test
    @DisplayName("自增接口 TTL 为 0 或负数返回 400：EXPIRE 0 会让 Redis 立刻删 key，计数永远从 1 开始")
    void incrementRejectsNonPositiveTtl() throws Exception {
        // 改前是 200 + value=1 + ttlSeconds=0：看起来自增成功，实际 key 当场被删，
        // 下一次调用又从 1 开始，客户端完全看不出计数器失效
        when(counterService.increment("x", Duration.ofSeconds(0)))
                .thenThrow(new IllegalArgumentException("ttl 必须是正数，收到 0"));
        when(counterService.increment("x", Duration.ofSeconds(-5)))
                .thenThrow(new IllegalArgumentException("ttl 必须是正数，收到 -5"));

        for (String ttl : new String[]{"0", "-5"}) {
            mvc.perform(get("/redis/counter/x").param("ttlSeconds", ttl))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.title").value("参数不合法"))
                    .andExpect(jsonPath("$.detail").value("ttl 必须是正数，收到 " + ttl));
        }
    }

    @Test
    @DisplayName("重置接口走 POST，返回空体")
    void resetDelegatesToService() throws Exception {
        mvc.perform(post("/redis/counter/login/reset"))
                .andExpect(status().isOk());

        verify(counterService).reset("login");
    }

    @Test
    @DisplayName("限流放行返回 200，body 里 allowed=true")
    void limitAllowedIs200() throws Exception {
        when(counterService.tryAcquire("api", 3, Duration.ofSeconds(10))).thenReturn(true);

        mvc.perform(get("/redis/limit/api"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed").value(true))
                .andExpect(jsonPath("$.limit").value(3))
                .andExpect(jsonPath("$.windowSeconds").value(10));
    }

    @Test
    @DisplayName("限流拒绝返回 429——不能退化成 200 + allowed=false，那样网关和客户端都看不到限流")
    void limitRejectedIs429() throws Exception {
        when(counterService.tryAcquire("api", 2, Duration.ofSeconds(10))).thenReturn(false);

        mvc.perform(get("/redis/limit/api").param("limit", "2"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.allowed").value(false))
                .andExpect(jsonPath("$.limit").value(2));
    }

    @Test
    @DisplayName("写缓存：请求体 value/ttlSeconds 绑定后转成 Duration")
    void putBindsTtlSeconds() throws Exception {
        mvc.perform(post("/redis/cache/user:1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"value":"张三","ttlSeconds":120}
                                """))
                .andExpect(status().isOk());

        verify(cacheService).put("user:1", "张三", Duration.ofSeconds(120));
    }

    @Test
    @DisplayName("读缓存命中返回 200 与原值")
    void getHitIs200() throws Exception {
        // 故意用 ASCII：standaloneSetup 下 String 走 StringHttpMessageConverter，
        // 默认字符集不是 UTF-8，中文会被写成 ??，断言失败但代码没错
        when(cacheService.get("user:1")).thenReturn(Optional.of("zhangsan"));

        mvc.perform(get("/redis/cache/user:1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").value("zhangsan"));
    }

    @Test
    @DisplayName("读缓存未命中返回 404，而不是 200 + null")
    void getMissIs404() throws Exception {
        when(cacheService.get(anyString())).thenReturn(Optional.empty());

        mvc.perform(get("/redis/cache/none"))
                .andExpect(status().isNotFound())
                // 改前是零字节 body：前端按信封解析拿到空串，只能自己编"缓存不存在"
                .andExpect(jsonPath("$.title").value("缓存未命中"))
                .andExpect(jsonPath("$.detail").value("缓存未命中：none"))
                .andExpect(jsonPath("$.key").value("none"));
    }

    @Test
    @DisplayName("删缓存回显 deleted 布尔值")
    void evictReturnsDeletedFlag() throws Exception {
        when(cacheService.evict("user:1")).thenReturn(true);
        when(cacheService.evict("ghost")).thenReturn(false);

        mvc.perform(delete("/redis/cache/user:1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deleted").value(true));
        mvc.perform(delete("/redis/cache/ghost"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deleted").value(false));
    }

    @Test
    @DisplayName("写缓存 body 缺 ttlSeconds 返回 400：record 的 int 没有默认值，不能悄悄当 0 过期")
    void putWithoutTtlIsRejected() throws Exception {
        // 这条钉住的是"别给 CacheEntry.ttlSeconds 加默认值假装宽容"——
        // 缺 TTL 的写入在业务上几乎总是漏传，静默按 0 处理等于写进去立刻没了
        mvc.perform(post("/redis/cache/k")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":\"v\"}"))
                .andExpect(status().isBadRequest());

        verify(cacheService, org.mockito.Mockito.never()).put(anyString(), any(), any());
    }

    @Test
    @DisplayName("写缓存：ttlSeconds 为 0 或负数返回 400，不再打到 Redis 变 500 或静默永久缓存")
    void putRejectsNonPositiveTtl() throws Exception {
        for (int ttl : new int[]{0, -5}) {
            mvc.perform(post("/redis/cache/k")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"value\":\"v\",\"ttlSeconds\":" + ttl + "}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.title").value("参数不合法"))
                    .andExpect(jsonPath("$.detail").value("ttlSeconds 必须是正整数，收到 " + ttl));
        }

        verify(cacheService, org.mockito.Mockito.never()).put(anyString(), any(), any());
    }
}
