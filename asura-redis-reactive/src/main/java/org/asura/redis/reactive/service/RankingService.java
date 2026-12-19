package org.asura.redis.reactive.service;

import org.asura.redis.reactive.config.SessionProperties;
import org.asura.redis.reactive.domain.RankingEntry;
import org.asura.redis.reactive.SessionKeys;
import org.springframework.data.redis.core.ReactiveRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.data.domain.Range;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * 活跃榜，基于 ZSet。
 *
 * <p>{@code reverseRangeWithScores} 直接返回 {@code Flux<Tuple>}：只订阅前 N 条时，
 * 后续元素根本不会被创建，也不需要"先查出来再截断"。命令式版本要拿 {@code Set} 再排序截断，
 * 元素多的时候这一步就是内存浪费。</p>
 */
@Service
public class RankingService {

    private final ReactiveRedisTemplate<String, Object> template;
    private final SessionKeys keys;
    private final SessionProperties properties;

    public RankingService(ReactiveRedisTemplate<String, Object> template, SessionKeys keys,
            SessionProperties properties) {
        this.template = template;
        this.keys = keys;
        this.properties = properties;
    }

    /**
     * 前 N 名，按分数从高到低。分数小于等于 0 的（登出减分减到 0 的）不展示。
     *
     * <p>{@code requested} 来自 query 参数，所以两条限制都要有：非正数按 10 条兜底，
     * 任何入参都要再被 {@code ranking-size} 封顶。原写法只在 {@code requested > 0} 分支取 min，
     * 传 {@code top=0} 时会直接返回 10 条，越过配置上限。
     */
    public Flux<RankingEntry> top(int requested) {
        int limit = Math.min(requested <= 0 ? 10 : requested, properties.rankingSize());

        // Spring Data Redis 4 用 Range<Long> 表达下标区间，不再接受 (start, end) 两个参数
        return template.opsForZSet().reverseRangeWithScores(keys.ranking(), Range.closed(0L, (long) (limit - 1)))
                .filter(tuple -> tuple.getScore() != null && tuple.getScore() > 0)
                .index()
                .map(indexed -> new RankingEntry(indexed.getT1() + 1,
                        String.valueOf(indexed.getT2().getValue()),
                        indexed.getT2().getScore()));
    }

    /**
     * 某个用户的分数与名次。
     *
     * <p>名次要真查：{@code reverseRank} 就是 ZREVRANK，O(log N)，和 {@code score} 一起 {@code zip} 发出去，
     * 仍是并发一次往返。原来只返回分数、rank 恒填 0，与 {@link RankingEntry} 里"名次从 1 开始"的约定矛盾，
     * 调用方也分不清"没上榜"和"第一名"——接口 {@code /api/ranking/{userId}} 上尤其明显。</p>
     *
     * <p>没上过榜（ZSCORE 空）时返回 {@code rank=0, score=0}，0 是"无名次"的哨兵值，不会与真实名次冲突。</p>
     */
    public Mono<RankingEntry> of(String userId) {
        String rankingKey = keys.ranking();
        Mono<Double> score = template.opsForZSet().score(rankingKey, userId).defaultIfEmpty(0.0);
        // ZREVRANK 从 0 开始数，对外 +1；成员不存在时补 -1，再翻成哨兵 0
        Mono<Long> rank = template.opsForZSet().reverseRank(rankingKey, userId).defaultIfEmpty(-1L);

        return Mono.zip(score, rank)
                .map(tuple -> new RankingEntry(tuple.getT2() < 0 ? 0L : tuple.getT2() + 1, userId, tuple.getT1()));
    }
}
