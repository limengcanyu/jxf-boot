package org.asura.async.web.dto;

import java.time.Instant;

/**
 * 异步任务已受理。返回 202 而不是 200：任务还没做完，别让调用方以为已经落库。
 */
public record AuditAcceptedView(String orderNo, Instant acceptedAt) {
}
