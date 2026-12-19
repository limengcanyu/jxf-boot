package org.asura.mybatisplus.druid.multi.datasource.web.dto;

import java.time.Instant;

import org.asura.mybatisplus.druid.multi.datasource.domain.User;

public record UserResponse(Long id, String username, String displayName, int orderCount, Instant createdAt) {

    public static UserResponse from(User user) {
        return new UserResponse(user.id(), user.username(), user.displayName(), user.orderCount(),
                user.createdAt());
    }
}
