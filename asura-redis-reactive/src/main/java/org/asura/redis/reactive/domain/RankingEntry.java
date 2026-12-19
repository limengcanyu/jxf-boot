package org.asura.redis.reactive.domain;

/**
 * 排行榜条目。
 *
 * @param rank  名次，从 1 开始
 * @param userId 用户编号
 * @param score  分数
 */
public record RankingEntry(long rank, String userId, double score) {
}
