package org.asura.restful.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

/**
 * 用户响应。不含 {@code password}——实体里有，映射时手工排除。
 *
 * <p>{@code @JsonFormat} 是必需的：`spring.jackson.date-format` 只对 {@code java.util.Date}
 * 生效，{@code LocalDateTime} 走 {@code JavaTimeModule}，不加注解序列化出来是
 * {@code 2026-12-11T10:10:09.75517}，和配置里写的 {@code yyyy-MM-dd HH:mm:ss} 不一致。
 */
@Schema(description = "用户响应")
public record UserResponse(
        @Schema(description = "用户ID") String id,
        @Schema(description = "用户名") String username,
        @Schema(description = "邮箱") String email,
        @Schema(description = "手机号") String phone,
        @Schema(description = "昵称") String nickname,
        @Schema(description = "状态") Integer status,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        @Schema(description = "创建时间") LocalDateTime createdAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        @Schema(description = "更新时间") LocalDateTime updatedAt) {
}
