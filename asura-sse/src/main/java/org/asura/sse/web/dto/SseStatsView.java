package org.asura.sse.web.dto;

/**
 * SSE 运行状态。判断"连接是不是在泄漏"就看这几个数：连接数只增不减、事件数在涨但送达数一直为 0，
 * 都是该查的信号。
 *
 * @param connections  当前活跃连接数
 * @param channels     当前订阅涉及的频道数
 * @param events       累计发布事件数（也就是当前事件序号）
 * @param buffered     回放缓冲里的事件条数
 * @param heartbeats   已执行的心跳轮次
 * @param onlineClient 当前在线的 clientId 个数（一个 client 可能开多条连接）
 */
public record SseStatsView(int connections,
                           long channels,
                           long events,
                           int buffered,
                           long heartbeats,
                           long onlineClient) {
}