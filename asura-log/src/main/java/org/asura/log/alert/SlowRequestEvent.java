package org.asura.log.alert;

/**
 * 慢请求事件。
 *
 * <p>不再继承 {@code ApplicationEvent}：Spring 4.2 起 {@code publishEvent} 接受任意对象，
 * 监听方按类型匹配即可。少一层继承，事件本身也不会被强制带一个没用的 {@code source}。
 *
 * @param requestKey 形如 {@code GET:/api/user}
 * @param durationMs 耗时（毫秒，保留小数）
 * @param clientIp   客户端 IP
 * @param params     已脱敏的参数
 */
public record SlowRequestEvent(String requestKey, double durationMs, String clientIp, String params) {
}
