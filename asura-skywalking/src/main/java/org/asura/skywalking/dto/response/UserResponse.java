package org.asura.skywalking.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

/**
 * 用户响应。
 *
 * <p>{@code @JsonFormat} 是必需的：{@code LocalDateTime} 走 {@code JavaTimeModule}，
 * 不受 {@code spring.jackson.date-format} 控制。整改前实测输出
 * {@code "createdAt":"2026-12-11T11:19:51.35358"}，和 API 文档里写的
 * {@code yyyy-MM-dd HH:mm:ss} 对不上。
 */
@Schema(description = "用户响应")
public record UserResponse(
        @Schema(description = "用户ID") Long id,
        @Schema(description = "用户名") String username,
        @Schema(description = "邮箱") String email,
        @Schema(description = "手机号") String phone,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        @Schema(description = "创建时间") LocalDateTime createdAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        @Schema(description = "更新时间") LocalDateTime updatedAt) {
}
