package org.asura.sse.domain;

import java.time.Instant;

/**
 * 一条推送事件。
 * <p>
 * {@code id} 是全局单调递增的序号，不是 UUID：SSE 断线重连时浏览器会把最后收到的 id 放在
 * {@code Last-Event-ID} 请求头里，服务端要能"从这个 id 之后"继续发。UUID 做不到这件事。
 *
 * @param id      全局递增序号，同时作为 SSE 的 event id
 * @param channel 频道，null 表示发给所有连接
 * @param type    SSE 事件名，对应前端 {@code eventSource.addEventListener('type', ...)}
 * @param payload 业务数据，交由 Jackson 序列化成 JSON
 */
public record SseEvent(long id, String channel, String type, Object payload, Instant createdAt) {
}