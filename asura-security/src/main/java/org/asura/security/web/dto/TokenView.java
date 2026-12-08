package org.asura.security.web.dto;

import java.time.Instant;
import java.util.List;

/**
 * 登录成功的返回。
 *
 * @param accessToken 访问令牌
 * @param tokenType   固定 Bearer
 * @param expiresAt   过期时间（UTC），前端据此在过期前刷新，而不是等 401 猜
 * @param username    用户名
 * @param roles       角色名
 */
public record TokenView(String accessToken, String tokenType, Instant expiresAt, String username, List<String> roles) {
}