package org.asura.redis.reactive.web.dto;

public record LoginRequest(String userId, String username, String ip) {

    public LoginRequest {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId 不能为空");
        }
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("username 不能为空");
        }
        if (ip == null || ip.isBlank()) {
            throw new IllegalArgumentException("ip 不能为空");
        }
    }
}
