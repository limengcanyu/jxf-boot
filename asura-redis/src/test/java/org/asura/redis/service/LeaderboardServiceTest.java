package org.asura.redis.service;

import org.asura.redis.RedisKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;

class LeaderboardServiceTest {

    private ZSetOperations<String, String> zset;

    private LeaderboardService service;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        StringRedisTemplate template = mock(StringRedisTemplate.class);
        zset = mock(ZSetOperations.class);
        when(template.opsForZSet()).thenReturn(zset);
        service = new LeaderboardService(template, new RedisKeys("asura"));
    }

    private static ZSetOperations.TypedTuple<String> tuple(String member, Double score) {
        return new ZSetOperations.TypedTuple<>() {
            @Override
            public String getValue() {
                return member;
            }

            @Override
            public Double getScore() {
                return score;
            }

            @Override
            public int compareTo(ZSetOperations.TypedTuple<String> other) {
                return Double.compare(score, other.getScore());
            }
        };
    }

    @Test
    @DisplayName("increment 返回累计分数；脚本返回 null 时降级成 0")
    void incrementReturnsScoreOrZero() {
        when(zset.incrementScore("asura:rank:daily", "U-1", 2.0)).thenReturn(5.0);
        when(zset.incrementScore("asura:rank:daily", "U-2", 1.0)).thenReturn(null);

        assertThat(service.increment("daily", "U-1", 2.0)).isEqualTo(5.0);
        assertThat(service.increment("daily", "U-2", 1.0)).isZero();
    }

    @Test
    @DisplayName("top 按名次从 1 递增，score 为 null 记 0")
    void topAssignsRanks() {
        Set<ZSetOperations.TypedTuple<String>> tuples = new LinkedHashSet<>();
        tuples.add(tuple("U-1", 10.0));
        tuples.add(tuple("U-2", null));
        when(zset.reverseRangeWithScores("asura:rank:daily", 0, 4)).thenReturn(tuples);

        List<LeaderboardService.RankEntry> top = service.top("daily", 5);

        assertThat(top).hasSize(2);
        assertThat(top.get(0)).isEqualTo(new LeaderboardService.RankEntry("U-1", 10.0, 1));
        assertThat(top.get(1)).isEqualTo(new LeaderboardService.RankEntry("U-2", 0.0, 2));
    }

    @Test
    @DisplayName("top 在空榜时返回空列表，不是 NPE")
    void topHandlesNull() {
        when(zset.reverseRangeWithScores("asura:rank:daily", 0, 9)).thenReturn(null);

        assertThat(service.top("daily", 10)).isEmpty();
    }

    @Test
    @DisplayName("topN <= 0 时至少取一条，避免 0,-1 这种越界区间")
    void topWithZeroStillQueriesOne() {
        when(zset.reverseRangeWithScores("asura:rank:daily", 0, 0)).thenReturn(Set.of());

        assertThat(service.top("daily", 0)).isEmpty();
        verify(zset).reverseRangeWithScores("asura:rank:daily", 0, 0);
    }

    @Test
    @DisplayName("rankOf 把 Redis 的 0 基下标转成 1 基名次，不在榜上返回 0")
    void rankOfConvertsToHumanRank() {
        when(zset.reverseRank("asura:rank:daily", "U-1")).thenReturn(2L);
        when(zset.reverseRank("asura:rank:daily", "U-9")).thenReturn(null);

        assertThat(service.rankOf("daily", "U-1")).isEqualTo(3);
        assertThat(service.rankOf("daily", "U-9")).isZero();
    }

    @Test
    @DisplayName("增量是 NaN/Infinity 时拒绝：Redis 会回 resulting score is not a number，错误里没有入参")
    void rejectsNonFiniteDelta() {
        assertThatThrownBy(() -> service.increment("daily", "U-1", Double.NaN))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("有限数");
        assertThatThrownBy(() -> service.increment("daily", "U-1", Double.POSITIVE_INFINITY))
                .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(zset);
    }

    @Test
    @DisplayName("trim 的保留名次为负数时拒绝：removeRange(0,0) 只会删掉最低一条，越清理越少")
    void rejectsNegativeKeep() {
        assertThatThrownBy(() -> service.trim("daily", -1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("负数");

        verifyNoInteractions(zset);
    }

    @Test
    @DisplayName("keep=0 是合法的：意思是清空整个榜，不该当成非法值拒绝")
    void trimZeroClearsAll() {
        service.trim("daily", 0);

        // keep=0 → 删除区间 0..-1，正好是整个榜
        verify(zset).removeRange(eq("asura:rank:daily"), eq(0L), eq(-1L));
    }

    @Test
    @DisplayName("trim 保留前 N 名：删除区间是 0 到 -(N+1)，即保留最大的 N 个")
    void trimRemovesLowest() {
        service.trim("daily", 3);

        verify(zset).removeRange(eq("asura:rank:daily"), eq(0L), eq(-4L));
    }
}
