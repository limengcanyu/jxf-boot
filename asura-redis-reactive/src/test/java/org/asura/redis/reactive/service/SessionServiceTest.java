package org.asura.redis.reactive.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.asura.redis.reactive.SessionKeys;
import org.asura.redis.reactive.config.SessionProperties;
import org.asura.redis.reactive.domain.SessionStats;
import org.asura.redis.reactive.domain.UserSession;
import org.asura.redis.reactive.exception.SessionNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.ReactiveHashOperations;
import org.springframework.data.redis.core.ReactiveRedisTemplate;
import org.springframework.data.redis.core.ReactiveZSetOperations;
import org.springframework.data.redis.serializer.SerializationException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/**
 * 会话服务的响应式单测：Redis 操作全部 mock，只验证"发了几条命令、按什么顺序、结果怎么翻译"。
 *
 * <p>响应式服务最容易被写坏的不是逻辑，而是<b>订阅顺序</b>：`flatMap` 换成 `then`、少一个 `then`
 * 都会让"写 Hash → 设 TTL → 加分"变成并发或漏执行，而 mock 单测恰好能把顺序钉住。
 */
class SessionServiceTest {

    private ReactiveRedisTemplate<String, Object> template;

    private ReactiveHashOperations<String, Object, Object> hashOps;

    private ReactiveZSetOperations<String, Object> zSetOps;

    private SessionService service;

    private List<String> calls;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        template = mock(ReactiveRedisTemplate.class);
        hashOps = mock(ReactiveHashOperations.class);
        zSetOps = mock(ReactiveZSetOperations.class);
        when(template.opsForHash()).thenReturn(hashOps);
        when(template.opsForZSet()).thenReturn(zSetOps);

        SessionProperties properties = new SessionProperties("asura", Duration.ofMinutes(30), 100);
        service = new SessionService(template, new SessionKeys(properties), properties);
        calls = new ArrayList<>();
    }

    @Test
    @DisplayName("login 按 putAll → expire → 排行榜加分的顺序执行，顺序错了就会写出没有 TTL 的会话")
    void loginRunsStepsInOrder() {
        when(hashOps.putAll(anyString(), any()))
                .thenReturn(Mono.fromRunnable(() -> calls.add("putAll")).thenReturn(true));
        when(template.expire(anyString(), eq(Duration.ofMinutes(30))))
                .thenReturn(Mono.fromRunnable(() -> calls.add("expire")).thenReturn(true));
        when(zSetOps.incrementScore(anyString(), anyString(), anyDouble()))
                .thenReturn(Mono.fromRunnable(() -> calls.add("zincr")).thenReturn(1.0));

        StepVerifier.create(service.login("u1", "张三", "10.0.0.1"))
                .assertNext(session -> {
                    assertThat(session.userId()).isEqualTo("u1");
                    assertThat(session.username()).isEqualTo("张三");
                    assertThat(session.loginAtEpochMilli()).isPositive();
                })
                .verifyComplete();

        assertThat(calls).containsExactly("putAll", "expire", "zincr");
    }

    @Test
    @DisplayName("login 写的 Hash 字段与 key 都对得上，TTL 用的是配置值")
    void loginWritesConfiguredKeyAndTtl() {
        when(hashOps.putAll(anyString(), any())).thenReturn(Mono.just(true));
        when(template.expire(anyString(), any())).thenReturn(Mono.just(true));
        when(zSetOps.incrementScore(anyString(), anyString(), anyDouble())).thenReturn(Mono.just(1.0));

        service.login("u1", "张三", "10.0.0.1").block();

        verify(hashOps).putAll(eq("asura:session:u1"), any());
        verify(template).expire("asura:session:u1", Duration.ofMinutes(30));
        // 分数语义是"累计登录次数"，所以是 ZINCRBY，重复登录会叠加——这一点由 SessionApiIT 的排名用例钉住
        verify(zSetOps).incrementScore("asura:ranking", "u1", 1.0);
    }

    @Test
    @DisplayName("login 把 userId 归一：Hash、TTL、榜单成员三处都是 trim 后的同一个字符串")
    void loginTrimsUserIdEverywhere() {
        when(hashOps.putAll(anyString(), any())).thenReturn(Mono.just(true));
        when(template.expire(anyString(), any())).thenReturn(Mono.just(true));
        when(zSetOps.incrementScore(anyString(), anyString(), anyDouble())).thenReturn(Mono.just(1.0));

        UserSession session = service.login(" u1 ", "张三", "10.0.0.1").block();

        assertThat(session).isNotNull();
        assertThat(session.userId()).isEqualTo("u1");
        verify(hashOps).putAll(eq("asura:session:u1"), any());
        verify(template).expire("asura:session:u1", Duration.ofMinutes(30));
        // 榜单成员也必须是 u1：写成 " u1 " 就是同一个人两个名次
        verify(zSetOps).incrementScore("asura:ranking", "u1", 1.0);
    }

    @Test
    @DisplayName("find 把 Flux<Entry> 收成 Map 后还原会话")
    void findCollectsEntriesIntoSession() {
        when(hashOps.entries("asura:session:u1")).thenReturn(Flux.just(
                Map.entry((Object) "username", (Object) "张三"),
                Map.entry((Object) "ip", (Object) "10.0.0.1"),
                Map.entry((Object) "loginAt", (Object) 1796816469114L)));

        StepVerifier.create(service.find("u1"))
                .assertNext(session -> {
                    assertThat(session.username()).isEqualTo("张三");
                    assertThat(session.loginAtEpochMilli()).isEqualTo(1796816469114L);
                })
                .verifyComplete();
    }

    @Test
    @DisplayName("find 用归一后的 userId 读 key，返回的对象里也不带空白")
    void findTrimsUserId() {
        when(hashOps.entries("asura:session:u1")).thenReturn(Flux.just(
                Map.entry((Object) "username", (Object) "张三"),
                Map.entry((Object) "ip", (Object) "10.0.0.1"),
                Map.entry((Object) "loginAt", (Object) 1000L)));

        UserSession session = service.find(" u1 ").block();

        assertThat(session).isNotNull();
        assertThat(session.userId()).isEqualTo("u1");
        verify(hashOps).entries("asura:session:u1");
    }

    @Test
    @DisplayName("loginAt 是字符串 → 按会话不存在处理；原来是 ClassCastException 落 500，脏读计数还不动")
    void findTreatsNonNumericLoginAtAsMissing() {
        when(hashOps.entries("asura:session:u1")).thenReturn(Flux.just(
                Map.entry((Object) "username", (Object) "张三"),
                Map.entry((Object) "ip", (Object) "10.0.0.1"),
                Map.entry((Object) "loginAt", (Object) "123")));

        StepVerifier.create(service.find("u1"))
                .expectError(SessionNotFoundException.class)
                .verify();

        // 500 会说"服务内部错误"，调用方只会重试；404 + 计数才说明是这条数据坏了
        assertThat(corruptReads()).isEqualTo(1L);
    }

    @Test
    @DisplayName("find 查不到抛 SessionNotFoundException，而不是返回空对象")
    void findFailsWithNotFoundWhenKeyMissing() {
        when(hashOps.entries("asura:session:u404")).thenReturn(Flux.empty());

        StepVerifier.create(service.find("u404"))
                .expectError(SessionNotFoundException.class)
                .verify();

        // key 不存在是"没登录过"，不是脏数据：filter 一恒真，空 Hash 会被当成有会话塞进 fromHash，
        // 抛出来再被 isUnreadable 接住，结果同样是 404，但脏读计数会凭空 +1，监控上分不出"过期"和"数据坏了"
        assertThat(corruptReads()).isZero();
    }

    @Test
    @DisplayName("logout 删 Hash 并把成员从 ZSet 直接摘掉，不看分数剩多少")
    void logoutRemovesMemberFromRanking() {
        when(template.delete("asura:session:u1")).thenReturn(Mono.just(1L));
        when(zSetOps.remove("asura:ranking", "u1")).thenReturn(Mono.just(1L));

        StepVerifier.create(service.logout("u1")).verifyComplete();

        verify(template).delete("asura:session:u1");
        verify(zSetOps).remove("asura:ranking", "u1");
    }

    @Test
    @DisplayName("logout 不再 ZINCRBY -1：重复登录过的人减一次分回不到 0，会永远挂在活跃榜上")
    void logoutNeverDecrementsScore() {
        when(template.delete("asura:session:u1")).thenReturn(Mono.just(1L));
        when(zSetOps.remove("asura:ranking", "u1")).thenReturn(Mono.just(1L));

        service.logout("u1").block();

        verify(zSetOps, never()).incrementScore(anyString(), anyString(), anyDouble());
    }

    @Test
    @DisplayName("logout 一个没有会话的用户报不存在，且不动排行榜")
    void logoutFailsWhenSessionMissing() {
        // DEL 返回 0 = 这个会话根本不存在，此时不该去动 ZSet
        when(template.delete("asura:session:u404")).thenReturn(Mono.just(0L));

        StepVerifier.create(service.logout("u404"))
                .expectError(SessionNotFoundException.class)
                .verify();

        verify(zSetOps, never()).remove(anyString(), any());
    }

    @Test
    @DisplayName("DEL 没有返回值时按不存在处理，不能静默返回 204 让调用方以为登出了")
    void logoutTreatsEmptyDeleteResultAsMissing() {
        when(template.delete("asura:session:u1")).thenReturn(Mono.empty());

        StepVerifier.create(service.logout("u1"))
                .expectError(SessionNotFoundException.class)
                .verify();

        verify(zSetOps, never()).remove(anyString(), any());
    }

    @Test
    @DisplayName("logout 只发一条 DEL 判存在，不再先 HLEN 再 DEL 两次往返")
    void logoutDetectsMissingSessionWithDeleteCountAlone() {
        when(template.delete("asura:session:u1")).thenReturn(Mono.just(1L));
        when(zSetOps.remove("asura:ranking", "u1")).thenReturn(Mono.just(1L));

        service.logout("u1").block();

        // HLEN 那一步已经不需要了：DEL 的返回值就是"这个会话存不存在"
        verify(hashOps, never()).size(anyString());
    }

    @Test
    @DisplayName("onlineUserIds 剥掉 key 前缀并按字典序排好")
    void onlineUserIdsStripsPrefixAndSorts() {
        when(template.keys("asura:session:*")).thenReturn(Flux.just(
                "asura:session:u3", "asura:session:u1", "asura:session:u2"));

        StepVerifier.create(service.onlineUserIds())
                .expectNext("u1", "u2", "u3")
                .verifyComplete();
    }

    @Test
    @DisplayName("stats 一次聚合三个指标；ttl 为 ZERO 时翻译成 -1（永不过期）")
    void statsTranslatesZeroTtlToMinusOne() {
        when(template.keys("asura:session:*")).thenReturn(Flux.just("asura:session:u1", "asura:session:u2"));
        when(zSetOps.size("asura:ranking")).thenReturn(Mono.just(2L));
        when(template.getExpire("asura:ranking")).thenReturn(Mono.just(Duration.ZERO));

        StepVerifier.create(service.stats())
                .assertNext(stats -> {
                    assertThat(stats.sessionCount()).isEqualTo(2L);
                    assertThat(stats.rankingSize()).isEqualTo(2L);
                    assertThat(stats.ttlSeconds()).isEqualTo(-1L);
                    assertThat(stats.corruptSessionReads()).isZero();
                })
                .verifyComplete();
    }

    @Test
    @DisplayName("stats 里 key 不存在时 ttl 翻译成 -2，ZSet 为空时 size 补 0")
    void statsTranslatesMissingToMinusTwo() {
        when(template.keys("asura:session:*")).thenReturn(Flux.empty());
        when(zSetOps.size("asura:ranking")).thenReturn(Mono.empty());
        when(template.getExpire("asura:ranking")).thenReturn(Mono.empty());

        StepVerifier.create(service.stats())
                .assertNext(stats -> {
                    assertThat(stats.sessionCount()).isZero();
                    assertThat(stats.rankingSize()).isZero();
                    assertThat(stats.ttlSeconds()).isEqualTo(-2L);
                })
                .verifyComplete();
    }

    @Test
    @DisplayName("stats 剩余 TTL 按秒返回")
    void statsReportsRemainingSeconds() {
        when(template.keys("asura:session:*")).thenReturn(Flux.just("asura:session:u1"));
        when(zSetOps.size("asura:ranking")).thenReturn(Mono.just(1L));
        when(template.getExpire("asura:ranking")).thenReturn(Mono.just(Duration.ofSeconds(90)));

        StepVerifier.create(service.stats())
                .assertNext(stats -> {
                    assertThat(stats.sessionCount()).isEqualTo(1L);
                    assertThat(stats.ttlSeconds()).isEqualTo(90L);
                })
                .verifyComplete();
    }

    @Test
    @DisplayName("Hash 里某个值不是 JSON → 按会话不存在处理，不把 SerializationException 漏成 500")
    void findTreatsUnreadableValueAsMissing() {
        // redis-cli 手工 HSET、其它语言写的 key 都是这个形态：反序列化直接炸
        when(hashOps.entries("asura:session:u1"))
                .thenReturn(Flux.error(new SerializationException("Unrecognized token 'zs'")));

        StepVerifier.create(service.find("u1"))
                .expectError(SessionNotFoundException.class)
                .verify();

        // 自愈是静默的，必须留观测点：/api/stats 的 corruptSessionReads 要能看到
        assertThat(corruptReads()).isEqualTo(1L);
    }

    @Test
    @DisplayName("Hash 缺 username → 按不存在处理；原来抛 IllegalStateException 直接白板 500")
    void findTreatsMissingFieldAsMissing() {
        when(hashOps.entries("asura:session:u1")).thenReturn(Flux.just(
                Map.entry((Object) "ip", (Object) "10.0.0.1"),
                Map.entry((Object) "loginAt", (Object) 1000L)));

        StepVerifier.create(service.find("u1"))
                .expectError(SessionNotFoundException.class)
                .verify();

        assertThat(corruptReads()).isEqualTo(1L);
    }

    @Test
    @DisplayName("Hash 里 username 是空串 → 按不存在处理；原来落的是 400「请求参数不合法」，怪到了调用方头上")
    void findTreatsBlankFieldAsMissing() {
        when(hashOps.entries("asura:session:u1")).thenReturn(Flux.just(
                Map.entry((Object) "username", (Object) ""),
                Map.entry((Object) "ip", (Object) "10.0.0.1"),
                Map.entry((Object) "loginAt", (Object) 1000L)));

        StepVerifier.create(service.find("u1"))
                .expectError(SessionNotFoundException.class)
                .verify();

        assertThat(corruptReads()).isEqualTo(1L);
    }

    @Test
    @DisplayName("读会话失败不污染下一次：脏 key 处理完之后正常会话照样能读")
    void corruptionDoesNotStick() {
        when(hashOps.entries("asura:session:bad")).thenReturn(Flux.error(new SerializationException("boom")));
        when(hashOps.entries("asura:session:u1")).thenReturn(Flux.just(
                Map.entry((Object) "username", (Object) "张三"),
                Map.entry((Object) "ip", (Object) "10.0.0.1"),
                Map.entry((Object) "loginAt", (Object) 1000L)));

        service.find("bad").onErrorResume(error -> Mono.empty()).block();
        UserSession session = service.find("u1").block();

        assertThat(session).isNotNull();
        assertThat(session.username()).isEqualTo("张三");
    }

    @Test
    @DisplayName("Redis 挂了不能伪装成 404：基础设施错误要原样冒出去，且不计入脏读")
    void findPropagatesInfrastructureErrors() {
        // 只有"数据读不出来"才该翻成 404。连不上 Redis 是另一回事，
        // 伪装成"会话不存在"会让调用方重新登录，然后把整个 Redis 事故掩盖过去
        when(hashOps.entries("asura:session:u1")).thenReturn(Flux.error(new RuntimeException("connection reset")));

        StepVerifier.create(service.find("u1"))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(RuntimeException.class)
                        .hasMessageContaining("connection reset"))
                .verify();

        assertThat(corruptReads()).isZero();
    }

    @Test
    @DisplayName("rawHash 对不存在的会话报 404：原来 200 + {}，和 GET /api/sessions/{id} 的 404 自相矛盾")
    void rawHashFailsWithNotFoundWhenKeyMissing() {
        when(hashOps.entries("asura:session:u404")).thenReturn(Flux.empty());

        StepVerifier.create(service.rawHash("u404"))
                .expectError(SessionNotFoundException.class)
                .verify();
    }

    @Test
    @DisplayName("rawHash 遇到读不出来的值也报 404，而不是 500")
    void rawHashTreatsUnreadableValueAsMissing() {
        when(hashOps.entries("asura:session:u1"))
                .thenReturn(Flux.error(new SerializationException("Unrecognized token 'zs'")));

        StepVerifier.create(service.rawHash("u1"))
                .expectError(SessionNotFoundException.class)
                .verify();

        assertThat(corruptReads()).isEqualTo(1L);
    }

    @Test
    @DisplayName("rawHash 返回原始字段，值仍是 Redis 里存的类型")
    void rawHashReturnsUntouchedFields() {
        when(hashOps.entries("asura:session:u1")).thenReturn(Flux.just(
                Map.entry((Object) "username", (Object) "张三"),
                Map.entry((Object) "ip", (Object) "10.0.0.1"),
                Map.entry((Object) "loginAt", (Object) 1000L)));

        StepVerifier.create(service.rawHash("u1"))
                .assertNext(fields -> {
                    assertThat(fields).hasSize(3);
                    assertThat(fields.get("loginAt")).isEqualTo(1000L);
                })
                .verifyComplete();
    }

    @Test
    @DisplayName("stats 返回的是值对象，不是三元组塞进 Map")
    void statsReturnsValueObject() {
        when(template.keys(anyString())).thenReturn(Flux.empty());
        when(zSetOps.size(anyString())).thenReturn(Mono.just(0L));
        when(template.getExpire(anyString())).thenReturn(Mono.empty());

        SessionStats stats = service.stats().block();

        assertThat(stats).isNotNull();
        assertThat(stats.ttlSeconds()).isEqualTo(-2L);
    }

    /** 脏读计数只对外暴露在 stats 里，单测就借 stats 读它，免得为一个计数器开 getter。 */
    private long corruptReads() {
        when(template.keys(anyString())).thenReturn(Flux.empty());
        when(zSetOps.size(anyString())).thenReturn(Mono.just(0L));
        when(template.getExpire(anyString())).thenReturn(Mono.empty());
        return service.stats().block().corruptSessionReads();
    }
}
