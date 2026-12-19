package org.asura.mybatis.plus.web.dto;

import org.asura.mybatis.plus.domain.User;

import java.time.LocalDateTime;

public record UserResponse(Long id, String username, int age, String email,
                           String status, String statusDescription, Long version, LocalDateTime createdAt) {

    public static UserResponse from(User user) {
        return new UserResponse(user.id(), user.username(), user.age(), user.email(),
                user.status().name(), user.status().description(), user.version(), user.createdAt());
    }
}
