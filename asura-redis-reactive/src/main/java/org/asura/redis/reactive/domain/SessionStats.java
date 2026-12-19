package org.asura.redis.reactive.domain;

/**
 * 一次聚合出来的三个指标。
 *
 * @param sessionCount 当前会话数（用 SCAN 数出来的）
 * @param rankingSize  ZSet 条目数
 * @param ttlSeconds   排行榜 key 的剩余存活秒数，{@code -1} 表示永不过期
 */
public record SessionStats(long sessionCount, long rankingSize, long ttlSeconds) {
}
