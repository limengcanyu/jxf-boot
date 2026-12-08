package org.asura.sse.web.dto;

/**
 * 状态变更已推送。
 *
 * @param eventId   事件序号，前端收到的 SSE event id 与它一致
 * @param delivered 实际送达的连接数；为 0 说明当前没人订阅，消息已进回放缓冲
 */
public record OrderStatusPublishedView(String orderNo, String status, long eventId, int delivered) {
}