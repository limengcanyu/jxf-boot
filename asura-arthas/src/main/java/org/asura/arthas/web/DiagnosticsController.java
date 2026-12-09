package org.asura.arthas.web;

import java.lang.management.ManagementFactory;

import org.asura.arthas.config.ArthasSettings;
import org.asura.arthas.config.DemoProperties;
import org.asura.arthas.web.dto.DiagnosticsStateResponse;
import org.asura.arthas.web.dto.PingResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 诊断自检：确认 agent 起来了、端口在哪、tunnel 有没有配。
 *
 * <p>这两个接口本身也是诊断素材：{@code watch} 拿它当靶子最简单——参数少、返回小、可以高频调。
 */
@RestController
@RequestMapping("/api/diagnostics")
public class DiagnosticsController {

    private final ArthasSettings arthasSettings;

    private final DemoProperties demoProperties;

    private final String applicationName;

    public DiagnosticsController(ArthasSettings arthasSettings, DemoProperties demoProperties,
            @Value("${spring.application.name:asura-arthas}") String applicationName) {
        this.arthasSettings = arthasSettings;
        this.demoProperties = demoProperties;
        this.applicationName = applicationName;
    }

    @GetMapping("/ping")
    public PingResponse ping() {
        return new PingResponse(true, applicationName, uptimeSeconds());
    }

    @GetMapping("/state")
    public DiagnosticsStateResponse state() {
        return new DiagnosticsStateResponse(
                applicationName,
                arthasSettings.agentId(),
                arthasSettings.telnetPort(),
                arthasSettings.httpPort(),
                arthasSettings.tunnelEnabled() ? arthasSettings.tunnelServer() : null,
                arthasSettings.tunnelEnabled(),
                demoProperties.latencyMillis(),
                uptimeSeconds());
    }

    private static long uptimeSeconds() {
        return ManagementFactory.getRuntimeMXBean().getUptime() / 1000;
    }
}
