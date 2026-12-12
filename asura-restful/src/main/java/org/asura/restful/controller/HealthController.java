package org.asura.restful.controller;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.asura.restful.dto.response.ApiResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/**
 * 业务层的"我是谁"接口。
 *
 * <p>整改前这里有两个接口，{@code /health} 和 {@code /health/detail}。后者返回的
 * {@code components} 里 {@code memory/storage/network} 三行是硬编码的 {@code "OK"}——
 * 内存打满、磁盘写不进去也照样回 OK，这种"健康检查"比没有更危险。
 *
 * <p>现在只保留 {@code /health}（服务标识 + 时间），真实的健康状态由 actuator 的
 * {@code /actuator/health} 提供，已经暴露在 {@code management.endpoints.web.exposure.include} 里。
 */
@RestController
@RequestMapping("/health")
@Tag(name = "健康检查", description = "服务标识与运行时间")
public class HealthController {

    private static final Logger log = LoggerFactory.getLogger(HealthController.class);

    private final String applicationName;
    private final String version;

    public HealthController(@Value("${spring.application.name:unknown}") String applicationName,
                            @Value("${asura.restful.version:unknown}") String version) {
        this.applicationName = applicationName;
        this.version = version;
    }

    @Operation(summary = "服务标识", description = "返回服务名、版本与服务器当前时间；真实依赖状态见 /actuator/health")
    @GetMapping
    public ResponseEntity<ApiResponse<HealthInfo>> health() {
        log.debug("健康检查请求");
        return ResponseEntity.ok(ApiResponse.success(
                new HealthInfo("UP", applicationName, version, LocalDateTime.now())));
    }

    /** 健康信息。原来是 60 行的内部静态类手写 getter/setter */
    public record HealthInfo(String status, String service, String version,
                             @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime timestamp) {
    }
}
