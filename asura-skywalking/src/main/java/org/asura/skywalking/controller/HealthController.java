package org.asura.skywalking.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.asura.skywalking.dto.response.CommonResponse;
import org.asura.skywalking.support.TraceIds;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 服务标识与链路自检。
 *
 * <p>整改前这两个接口挂在启动类上（类级 {@code @RequestMapping("/")} + 方法
 * {@code @GetMapping("/hello")} = {@code //hello}），且返回裸字符串。
 *
 * <p>{@code /api/trace} 是本模块最该有的一个接口：直接告诉你现在有没有挂 agent、
 * traceId / spanId 是什么。排查"为什么 UI 上看不到链路"时，第一步就是它——
 * 如果 {@code agentAttached=false}，问题在启动参数，不在代码。
 */
@RestController
@RequestMapping("/api")
@Tag(name = "服务自检", description = "服务标识与 SkyWalking 链路状态")
public class HealthController {

    private final String applicationName;
    private final String version;

    public HealthController(@Value("${spring.application.name:unknown}") String applicationName,
                            @Value("${asura.skywalking.version:1.0.0}") String version) {
        this.applicationName = applicationName;
        this.version = version;
    }

    @Operation(summary = "服务标识", description = "服务名与版本；真实健康状态见 /actuator/health")
    @GetMapping("/health")
    public ResponseEntity<CommonResponse<HealthInfo>> health() {
        return ResponseEntity.ok(CommonResponse.success(
                new HealthInfo("UP", applicationName, version, TraceIds.status().name())));
    }

    @Operation(summary = "链路状态", description = "当前 traceId / spanId，以及是否真的挂了 agent")
    @GetMapping("/trace")
    public ResponseEntity<CommonResponse<TraceInfo>> trace() {
        return ResponseEntity.ok(CommonResponse.success(
                new TraceInfo(TraceIds.current(), TraceIds.spanId(), TraceIds.status().name())));
    }

    public record HealthInfo(String status, String service, String version, String tracing) {
    }

    /** tracing: AGENT_MISSING（没挂 agent）/ NOT_INSTRUMENTED（agent 在但没埋到点）/ TRACED */
    public record TraceInfo(String traceId, int spanId, String tracing) {
    }
}
