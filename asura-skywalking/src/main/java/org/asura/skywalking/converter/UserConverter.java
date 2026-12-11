package org.asura.skywalking.converter;

import org.asura.skywalking.dto.response.UserResponse;
import org.asura.skywalking.entity.User;

/**
 * 实体 → 响应。原来这层转换写在 {@code UserResponse.fromVo(user)} 里，
 * DTO 反过来依赖实体；按项目约定放进 converter 包。
 */
public final class UserConverter {

    private UserConverter() {
    }

    public static UserResponse toResponse(User user) {
        if (user == null) {
            return null;
        }
        return new UserResponse(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                user.getPhone(),
                user.getCreatedAt(),
                user.getUpdatedAt());
    }
}
