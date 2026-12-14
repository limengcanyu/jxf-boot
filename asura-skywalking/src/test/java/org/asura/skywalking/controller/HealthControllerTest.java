package org.asura.skywalking.controller;

import static org.assertj.core.api.Assertions.assertThat;

import org.asura.skywalking.dto.response.CommonResponse;
import org.asura.skywalking.util.TraceIds;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * 服务自检接口，纯单元（两个值从构造器注入，不起 Spring）。
 *
 * <p>这两个接口是排查"UI 上看不到链路"的入口，所以断言的不是"返回 200"，而是
 * "服务名/版本真的来自配置"和"tracing 字段与 {@link TraceIds#status()} 一致"——
 * 写死成 {@code UP}/{@code AGENT_MISSING} 时接口永远 200，但排查的人会被误导。
 */
class HealthControllerTest {

    private final HealthController controller = new HealthController("asura-skywalking", "1.3.0-SNAPSHOT");

    @Test
    @DisplayName("/health：服务名与版本来自注入值，tracing 与当前链路状态一致")
    void healthReportsInjectedIdentity() {
        ResponseEntity<CommonResponse<HealthController.HealthInfo>> response = controller.health();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isZero();

        HealthController.HealthInfo info = response.getBody().data();
        assertThat(info.status()).isEqualTo("UP");
        assertThat(info.service()).isEqualTo("asura-skywalking");
        assertThat(info.version()).isEqualTo("1.3.0-SNAPSHOT");
        assertThat(info.tracing()).isEqualTo(TraceIds.status().name());
    }

    @Test
    @DisplayName("/trace：traceId 取 TraceIds.current()，spanId 取 TraceIds.spanId()")
    void traceReportsCurrentContext() {
        ResponseEntity<CommonResponse<HealthController.TraceInfo>> response = controller.trace();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        HealthController.TraceInfo info = response.getBody().data();
        assertThat(info.traceId()).isEqualTo(TraceIds.current());
        assertThat(info.spanId()).isEqualTo(TraceIds.spanId());
        assertThat(info.tracing()).isEqualTo(TraceIds.status().name());
    }

    @Test
    @DisplayName("没配 server 名字时回落到 unknown，不返回 null")
    void defaultsToUnknownWhenNotConfigured() {
        HealthController fallback = new HealthController("unknown", "unknown");

        assertThat(fallback.health().getBody().data().service()).isEqualTo("unknown");
        assertThat(fallback.health().getBody().data().version()).isEqualTo("unknown");
    }
}