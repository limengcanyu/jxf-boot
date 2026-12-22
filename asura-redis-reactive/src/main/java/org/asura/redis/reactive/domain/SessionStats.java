package org.asura.redis.reactive.domain;

/**
 * 一次聚合出来的四个指标：三个来自 Redis 的当前状态，一个是本进程的计数器。
 *
 * @param sessionCount        当前会话数（用 SCAN 数出来的）
 * @param rankingSize         ZSet 条目数
 * @param ttlSeconds          排行榜 key 的剩余存活秒数，{@code -1} 表示永不过期
 * @param corruptSessionReads 本进程启动以来"会话 Hash 读不出来、按不存在处理"的次数
 */
public record SessionStats(long sessionCount, long rankingSize, long ttlSeconds, long corruptSessionReads) {
}
