package org.asura.redis.service;

import org.asura.redis.support.RedisKeys;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 排行榜：ZSET 天然按分数有序，写入 O(logN)，取前 N 名 O(logN + N)。
 *
 * <p>分数相同时 Redis 按成员字典序排列，正式产品里通常把"时间戳"编码进分数尾部，实现"先到先排"。</p>
 */
@Service
public class LeaderboardService {

    public record RankEntry(String member, double score, long rank) {
    }

    private final StringRedisTemplate stringRedisTemplate;
    private final RedisKeys keys;

    public LeaderboardService(StringRedisTemplate stringRedisTemplate, RedisKeys keys) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.keys = keys;
    }

    public double increment(String board, String member, double delta) {
        Double score = stringRedisTemplate.opsForZSet().incrementScore(keys.leaderboard(board), member, delta);
        return score == null ? 0D : score;
    }

    public List<RankEntry> top(String board, int n) {
        Set<ZSetOperations.TypedTuple<String>> tuples = stringRedisTemplate.opsForZSet()
                .reverseRangeWithScores(keys.leaderboard(board), 0, Math.max(0, n - 1L));
        List<RankEntry> result = new ArrayList<>();
        if (tuples == null) {
            return result;
        }
        long rank = 1;
        for (ZSetOperations.TypedTuple<String> tuple : tuples) {
            result.add(new RankEntry(tuple.getValue(), tuple.getScore() == null ? 0D : tuple.getScore(), rank++));
        }
        return result;
    }

    /** 返回名次（从 1 开始），不在榜上返回 0。 */
    public long rankOf(String board, String member) {
        Long rank = stringRedisTemplate.opsForZSet().reverseRank(keys.leaderboard(board), member);
        return rank == null ? 0 : rank + 1;
    }

    /** 只保留前 N 名，防止冷数据无限增长。 */
    public void trim(String board, int keep) {
        stringRedisTemplate.opsForZSet().removeRange(keys.leaderboard(board), 0, -(keep + 1L));
    }
}