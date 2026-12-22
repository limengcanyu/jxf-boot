package org.asura.redis.reactive.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import org.asura.redis.reactive.SessionKeys;
import org.asura.redis.reactive.config.SessionProperties;
import org.asura.redis.reactive.domain.RankingEntry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.core.ReactiveRedisTemplate;
import org.springframework.data.redis.core.ReactiveZSetOperations;
import org.springframework.data.redis.core.ZSetOperations.TypedTuple;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/**
 * 活跃榜的单测：名次从 1 开始、分数 ≤ 0 的成员不展示、请求条数按配置封顶。
 *
 * <p>最后一个点最容易漏：`requested` 来自 query 参数，用户传 10000 就会把整个 ZSet 拉出来，
 * 所以必须用配置里的 `ranking-size` 兜住。
 */
class RankingServiceTest {

    private ReactiveRedisTemplate<String, Object> template;

    private ReactiveZSetOperations<String, Object> zSetOps;

    private RankingService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        template = mock(ReactiveRedisTemplate.class);
        zSetOps = mock(ReactiveZSetOperations.class);
        when(template.opsForZSet()).thenReturn(zSetOps);

        SessionProperties properties = new SessionProperties("asura", Duration.ofMinutes(30), 2);
        service = new RankingService(template, new SessionKeys(properties), properties);
    }

    @Test
    @DisplayName("名次从 1 开始，分数原样带出")
    void topNumbersEntriesFromOne() {
        TypedTuple<Object> first = tuple("u1", 3.0);
        TypedTuple<Object> second = tuple("u2", 2.0);
        when(zSetOps.reverseRangeWithScores(eq("asura:ranking"), any()))
                .thenReturn(Flux.just(first, second));

        StepVerifier.create(service.top(5))
                .assertNext(entry -> {
                    assertThat(entry.rank()).isEqualTo(1L);
                    assertThat(entry.userId()).isEqualTo("u1");
                    assertThat(entry.score()).isEqualTo(3.0);
                })
                .assertNext(entry -> {
                    assertThat(entry.rank()).isEqualTo(2L);
                    assertThat(entry.userId()).isEqualTo("u2");
                })
                .verifyComplete();
    }

    @Test
    @DisplayName("分数 ≤ 0 的成员被过滤，但不能因此在名次里留出空档")
    void topFiltersNonPositiveScoresWithoutGaps() {
        TypedTuple<Object> first = tuple("u1", 3.0);
        TypedTuple<Object> zero = tuple("gone", 0.0);
        TypedTuple<Object> third = tuple("u3", 1.0);
        when(zSetOps.reverseRangeWithScores(eq("asura:ranking"), any()))
                .thenReturn(Flux.just(first, zero, third));

        StepVerifier.create(service.top(10))
                .assertNext(entry -> assertThat(entry.rank()).isEqualTo(1L))
                .assertNext(entry -> {
                    assertThat(entry.rank()).isEqualTo(2L);
                    assertThat(entry.userId()).isEqualTo("u3");
                })
                .verifyComplete();
    }

    @Test
    @DisplayName("score 为 null 的条目被过滤：过滤条件不能直接拆箱，否则 NPE")
    void topSkipsTupleWithNullScore() {
        TypedTuple<Object> noScore = mock(TypedTuple.class);
        // 必须显式 stub 成 null：Mockito 对 Double 这类包装类型默认返回 0.0，
        // 不写这一行这条用例测的其实是"0 分被过滤"，null 那一支永远走不到
        when(noScore.getScore()).thenReturn(null);
        when(noScore.getValue()).thenReturn("broken");
        // 必须先造好 tuple 再 stub：tuple() 内部也会调 when()，写在 thenReturn(Flux.just(tuple(...)))
        // 的参数里会把上一条 stubbing 打断，报 UnfinishedStubbingException
        TypedTuple<Object> normal = tuple("u1", 2.0);
        when(zSetOps.reverseRangeWithScores(eq("asura:ranking"), any()))
                .thenReturn(Flux.just(normal, noScore));

        StepVerifier.create(service.top(10))
                .assertNext(entry -> assertThat(entry.userId()).isEqualTo("u1"))
                .verifyComplete();
    }

    @Test
    @DisplayName("没传 top 用默认 10 条，且仍被 ranking-size 封顶")
    void topUsesDefaultWhenNotProvided() {
        when(zSetOps.reverseRangeWithScores(eq("asura:ranking"), any())).thenReturn(Flux.empty());

        service.top(null).then().block();
        service.top(10_000).then().block();

        // 配置 ranking-size = 2，两种入参最后都只能取 [0, 1]——用户传 10000 不该把整个 ZSet 拉出来
        verify(zSetOps, times(2)).reverseRangeWithScores("asura:ranking", Range.closed(0L, 1L));
    }

    @Test
    @DisplayName("显式传 0 或负数报 400，不能静默按默认值返回一整页")
    void topRejectsNonPositiveRequest() {
        // 原来是 requested <= 0 一律当 10 条：调用方要"一条都不要"，却拿到满满一页，还没有任何信号
        assertThatThrownBy(() -> service.top(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("top 必须是正整数")
                .hasMessageContaining("0");
        assertThatThrownBy(() -> service.top(-5))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("-5");

        // 报错发生在发命令之前，不该有任何 Redis 往返
        verify(zSetOps, never()).reverseRangeWithScores(anyString(), any());
    }

    @Test
    @DisplayName("score 没上过榜时补 0，rank 用哨兵 0（没有名次就是没有）")
    void ofDefaultsToZeroScore() {
        when(zSetOps.score("asura:ranking", "u404")).thenReturn(Mono.empty());
        when(zSetOps.reverseRank("asura:ranking", "u404")).thenReturn(Mono.empty());

        StepVerifier.create(service.of("u404"))
                .assertNext(entry -> {
                    assertThat(entry.userId()).isEqualTo("u404");
                    assertThat(entry.score()).isZero();
                    assertThat(entry.rank()).isZero();
                })
                .verifyComplete();
    }

    @Test
    @DisplayName("of 用归一后的成员名查：「 u1 」与「u1」是同一个人")
    void ofTrimsUserId() {
        when(zSetOps.score("asura:ranking", "u1")).thenReturn(Mono.just(3.0));
        when(zSetOps.reverseRank("asura:ranking", "u1")).thenReturn(Mono.just(0L));

        StepVerifier.create(service.of(" u1 "))
                .assertNext(entry -> {
                    assertThat(entry.userId()).isEqualTo("u1");
                    assertThat(entry.rank()).isEqualTo(1L);
                })
                .verifyComplete();

        verify(zSetOps).score("asura:ranking", "u1");
        verify(zSetOps).reverseRank("asura:ranking", "u1");
    }

    @Test
    @DisplayName("score 查得到时原样返回，名次按 ZREVRANK 从 0 起算再 +1")
    void ofReturnsStoredScoreAndRealRank() {
        when(zSetOps.score("asura:ranking", "u1")).thenReturn(Mono.just(7.5));
        // ZREVRANK 是 0-based：返回 2 表示第三名。原实现 rank 恒为 0，与「名次从 1 开始」的约定矛盾
        when(zSetOps.reverseRank("asura:ranking", "u1")).thenReturn(Mono.just(2L));

        StepVerifier.create(service.of("u1"))
                .assertNext(entry -> {
                    assertThat(entry.score()).isEqualTo(7.5);
                    assertThat(entry.rank()).isEqualTo(3L);
                })
                .verifyComplete();

        verify(zSetOps).score(anyString(), eq("u1"));
        verify(zSetOps).reverseRank(anyString(), eq("u1"));
    }


    @SuppressWarnings("unchecked")
    private static TypedTuple<Object> tuple(Object value, double score) {
        TypedTuple<Object> tuple = mock(TypedTuple.class);
        when(tuple.getValue()).thenReturn(value);
        when(tuple.getScore()).thenReturn(score);
        return tuple;
    }

    @Test
    @DisplayName("ranking-size 比默认 10 大时，没传 top 就取 10 条，不是取满")
    void topUsesTenWhenRankingSizeIsLarger() {
        SessionProperties roomy = new SessionProperties("asura", Duration.ofMinutes(30), 100);
        RankingService wide = new RankingService(template, new SessionKeys(roomy), roomy);
        when(zSetOps.reverseRangeWithScores(eq("asura:ranking"), any())).thenReturn(Flux.empty());

        wide.top(null).then().block();
        wide.top(50).then().block();

        verify(zSetOps).reverseRangeWithScores("asura:ranking", Range.closed(0L, 9L));
        verify(zSetOps).reverseRangeWithScores("asura:ranking", Range.closed(0L, 49L));
    }
}
