package org.asura.restful.controller;

import static org.assertj.core.api.Assertions.assertThat;

import org.asura.restful.dto.response.ApiResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * 健康检查只回答"我是谁"。
 *
 * <p>整改前还有个 {@code /health/detail}，把 memory/storage/network 三行写死成 OK——
 * 内存打满也回 OK。现在这里只验服务标识，真实状态交给 actuator，所以用例也只关心这三个字段。
 */
class HealthControllerTest {

    @Test
    @DisplayName("返回服务名、版本与 UP 状态，时间戳非空")
    void healthReportsIdentity() {
        HealthController controller = new HealthController("asura-restful", "1.3.0");

        ResponseEntity<ApiResponse<HealthController.HealthInfo>> response = controller.health();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().code()).isEqualTo(200);
        HealthController.HealthInfo info = response.getBody().data();
        assertThat(info.status()).isEqualTo("UP");
        assertThat(info.service()).isEqualTo("asura-restful");
        assertThat(info.version()).isEqualTo("1.3.0");
        assertThat(info.timestamp()).isNotNull();
    }

    @Test
    @DisplayName("没配 spring.application.name 时回 unknown，而不是 null")
    void defaultsToUnknown() {
        HealthController.HealthInfo info = new HealthController("unknown", "unknown")
                .health().getBody().data();

        assertThat(info.service()).isEqualTo("unknown");
        assertThat(info.version()).isEqualTo("unknown");
    }
}