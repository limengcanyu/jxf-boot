package org.asura.sse.domain;

import java.time.Instant;

/**
 * 订单状态变更事件的数据体。推给前端的永远是这样的结构化对象，而不是拼好的字符串。
 */
public record OrderStatusEvent(String orderNo, String status, String remark, Instant updatedAt) {
}