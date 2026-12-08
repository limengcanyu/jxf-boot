package org.asura.security.security;

import java.time.Instant;
import java.util.List;

/**
 * 解析后的令牌内容。
 *
 * @param subject   用户名
 * @param roles     签发时的角色快照
 * @param expiresAt 过期时间
 * @param tokenId   jti，便于未来做吊销/审计（当前不使用撤销列表）
 */
public record JwtToken(String subject, List<String> roles, Instant expiresAt, String tokenId) {
}