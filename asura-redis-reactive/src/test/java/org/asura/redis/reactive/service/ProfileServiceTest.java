package org.asura.redis.reactive.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import org.asura.redis.reactive.SessionKeys;
import org.asura.redis.reactive.config.SessionProperties;
import org.asura.redis.reactive.domain.UserProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.ReactiveRedisTemplate;
import org.springframework.data.redis.core.ReactiveValueOperations;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/**
 * 资料缓存（Cache-Aside）的单测。
 *
 * <p>核心就一条：<b>缓存命中时绝不能回源</b>。`switchIfEmpty` 里如果直接写 `loadSlowly(...)` 而不是
 * `Mono.defer(() -> loadSlowly(...))`，回源码在组装阶段就执行了，命中缓存也照样查一次库——功能测试
 * 全绿、数据库连接数翻倍。这里用"mock 回源不可见"的方式把它钉住。
 */
class ProfileServiceTest {

    private static final Duration TTL = Duration.ofMinutes(30);

    private ReactiveRedisTemplate<String, Object> template;

    private ReactiveValueOperations<String, Object> valueOps;

    private ProfileService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        template = mock(ReactiveRedisTemplate.class);
        valueOps = mock(ReactiveValueOperations.class);
        when(template.opsForValue()).thenReturn(valueOps);

        SessionProperties properties = new SessionProperties("asura", TTL, 100);
        service = new ProfileService(template, new SessionKeys(properties), properties);
    }

    @Test
    @DisplayName("缓存命中直接返回，不回源、不重设缓存")
    void findReturnsCachedProfileWithoutReloading() {
        UserProfile cached = new UserProfile("u1", "缓存里的张三", "u1@asura.local", "平台组");
        when(valueOps.get("asura:user:u1")).thenReturn(Mono.just(cached));

        StepVerifier.create(service.find("u1"))
                .assertNext(profile -> assertThat(profile.username()).isEqualTo("缓存里的张三"))
                .verifyComplete();

        verify(valueOps, never()).set(anyString(), any(), any(Duration.class));
    }

    @Test
    @DisplayName("缓存未命中才回源，并把结果按配置 TTL 写回缓存")
    void findLoadsAndCachesOnMiss() {
        when(valueOps.get("asura:user:u1")).thenReturn(Mono.empty());
        when(valueOps.set(eq("asura:user:u1"), any(), eq(TTL))).thenReturn(Mono.just(true));

        StepVerifier.create(service.find("u1"))
                .assertNext(profile -> {
                    assertThat(profile.userId()).isEqualTo("u1");
                    assertThat(profile.username()).isEqualTo("user-u1");
                    assertThat(profile.email()).isEqualTo("u1@asura.local");
                })
                .verifyComplete();

        verify(valueOps).set("asura:user:u1", new UserProfile("u1", "user-u1", "u1@asura.local", "平台组"), TTL);
    }

    @Test
    @DisplayName("回源是真的慢（模拟 JDBC），不是瞬间返回")
    void loadSlowlyActuallyBlocks() {
        // parkNanos 被删掉不会改变返回值，但"回源很慢"正是这个演示服务要证明的前提
        // （Cache-Aside 的价值全在于挡住这次慢调用），删了它示例就退化成没有说服力的空壳。
        //
        // 只测一次 20ms 是不稳的：CI 上首次调用要冷加载类、JIT、建 boundedElastic 调度器，
        // 光这些开销就能把 20ms 盖过去——run 51736287013 就是这么漏的（本机 100%，
        // runner 上这条变异存活、整个 job 被判 FAIL）。改成连续回源 10 次、看总耗时：
        // 真 park 时下限是 10×20ms，变异后只剩 10 次框架开销，两者差一个数量级。
        // 但首轮必须**空跑热身**再计时：第一次进这条响应式链路要背上全部冷启动开销，
        // 算进去的话即使删掉 parkNanos 也能轻松越过门槛（asura-webflux 实测首轮 400ms）。
        int rounds = 10;
        for (int i = 0; i < rounds; i++) {
            String userId = "slow" + i;
            when(valueOps.get("asura:user:" + userId)).thenReturn(Mono.empty());
            when(valueOps.set(eq("asura:user:" + userId), any(), eq(TTL))).thenReturn(Mono.just(true));
        }

        StepVerifier.create(service.find("slow0")).expectNextCount(1).verifyComplete();

        long before = System.nanoTime();
        for (int i = 0; i < rounds; i++) {
            StepVerifier.create(service.find("slow" + i)).expectNextCount(1).verifyComplete();
        }
        long elapsedMillis = (System.nanoTime() - before) / 1_000_000;

        assertThat(elapsedMillis).isGreaterThanOrEqualTo(150L);
    }

    @Test
    @DisplayName("缓存里存了别的类型时当作未命中回源，不是 500")
    void findReloadsWhenCachedValueHasWrongType() {
        when(valueOps.get("asura:user:u1")).thenReturn(Mono.just("不是 UserProfile"));
        when(valueOps.set(eq("asura:user:u1"), any(), eq(TTL))).thenReturn(Mono.just(true));

        StepVerifier.create(service.find("u1"))
                .assertNext(profile -> assertThat(profile.username()).isEqualTo("user-u1"))
                .verifyComplete();

        // 关键在"覆盖掉脏缓存"：只回源不写回的话，这条脏数据每次都要再回源一次
        verify(valueOps).set(eq("asura:user:u1"), any(UserProfile.class), eq(TTL));
    }

    @Test
    @DisplayName("invoke 一次只回源一次：defer 保证回源码不被重复订阅")
    void findLoadsOnlyOncePerSubscription() {
        when(valueOps.get("asura:user:u1")).thenReturn(Mono.empty());
        when(valueOps.set(anyString(), any(), any(Duration.class))).thenReturn(Mono.just(true));

        service.find("u1").block();
        service.find("u1").block();

        // 两次独立订阅各回源一次是正常的；异常的是"一次订阅回源两次"
        verify(valueOps, org.mockito.Mockito.times(2)).set(eq("asura:user:u1"), any(), eq(TTL));
    }

    @Test
    @DisplayName("evict 删到 key 返回 true，没删到返回 false（delete 返回的是计数不是布尔）")
    void evictTranslatesDeleteCountToBoolean() {
        when(template.delete("asura:user:u1")).thenReturn(Mono.just(1L));
        when(template.delete("asura:user:u404")).thenReturn(Mono.just(0L));

        StepVerifier.create(service.evict("u1")).expectNext(true).verifyComplete();
        StepVerifier.create(service.evict("u404")).expectNext(false).verifyComplete();
    }
}