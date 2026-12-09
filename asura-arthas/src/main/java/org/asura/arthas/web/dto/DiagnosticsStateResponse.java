package org.asura.arthas.web.dto;

/**
 * 诊断通道的当前状态：agent 叫什么、telnet/http 端口在哪、有没有注册到 tunnel server。
 *
 * <p>这些信息在生产里属于内部细节，接口要挂在鉴权后面（或只在管理端口暴露）。示例为了能直接 curl 才放在主端口。
 */
public record DiagnosticsStateResponse(
        String applicationName,
        String agentId,
        int telnetPort,
        int httpPort,
        String tunnelServer,
        boolean tunnelEnabled,
        long latencyMillis,
        long uptimeSeconds) {
}
