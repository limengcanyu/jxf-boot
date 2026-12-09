package org.asura.arthas.web.dto;

/**
 * 诊断探针。字段给得少是故意的：{@code watch} / {@code tt} 演示时要看返回值和耗时，
 * 对象越小越好读。
 */
public record PingResponse(boolean pong, String applicationName, long uptimeSeconds) {
}
