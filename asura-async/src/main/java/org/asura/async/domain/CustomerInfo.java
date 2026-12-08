package org.asura.async.domain;

/**
 * 下游返回的用户信息。{@code workerThread} / {@code tenantSeen} 是为了让"上下文到底有没有传过去"
 * 变成可直接断言的事实，而不是靠翻日志猜。
 */
public record CustomerInfo(String customerId, String name, String tenantSeen, String workerThread) {
}
