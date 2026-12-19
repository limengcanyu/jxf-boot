package org.asura.sse.web.dto;

/**
 * 断开结果。
 */
public record DisconnectView(String clientId, int closed) {
}