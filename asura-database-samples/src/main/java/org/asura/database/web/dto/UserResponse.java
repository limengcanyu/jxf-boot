package org.asura.database.web.dto;

import org.asura.database.domain.User;

/**
 * 用户响应体。
 */
public record UserResponse(Long id, String name, Integer age, String email) {

    public static UserResponse from(User user) {
        return new UserResponse(user.id(), user.name(), user.age(), user.email());
    }
}
