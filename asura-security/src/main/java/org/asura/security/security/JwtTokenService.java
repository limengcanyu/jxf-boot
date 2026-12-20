package org.asura.security.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.asura.security.config.SecurityProperties;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * 签发与解析访问令牌。
 * <p>
 * 两个刻意的选择：
 * <ul>
 *   <li>字符集固定 UTF-8。{@code secret.getBytes()} 用平台默认字符集，同一份配置在
 *       Windows 与 Linux 上会算出不同的密钥，多实例部署时互相验签失败。</li>
 *   <li>{@code requireIssuer} + {@code clockSkewSeconds}。签发方与签发域写进令牌并强制校验，
 *       否则别的系统用同一个密钥签的令牌也能进；时钟偏移让小机群的时钟漂移不会造成随机 401。</li>
 * </ul>
 */
@Service
public class JwtTokenService {

    private static final String ROLES_CLAIM = "roles";

    private final SecretKey key;
    private final String issuer;
    private final java.time.Duration ttl;
    private final long clockSkewSeconds;

    public JwtTokenService(SecurityProperties properties) {
        SecurityProperties.Jwt jwt = properties.jwt();
        this.key = Keys.hmacShaKeyFor(jwt.secret().getBytes(StandardCharsets.UTF_8));
        this.issuer = jwt.issuer();
        this.ttl = jwt.ttl();
        this.clockSkewSeconds = jwt.clockSkewOrDefault().toSeconds();
    }

    /**
     * 把角色快照写进令牌，解析时不再查库。
     * 代价是角色变更要等令牌过期（默认 15 分钟）才生效，README 里写了什么时候必须改成查库。
     */
    public IssuedToken issue(String username, List<String> roles) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(ttl);
        String value = Jwts.builder()
                .issuer(issuer)
                .subject(username)
                .id(UUID.randomUUID().toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .claim(ROLES_CLAIM, roles)
                .signWith(key, Jwts.SIG.HS512)
                .compact();
        return new IssuedToken(value, expiresAt);
    }

    /**
     * 校验并解析。签名不对、已过期、issuer 不符、格式错误都会抛
     * {@link io.jsonwebtoken.JwtException}，由调用方决定怎么响应。
     */
    public JwtToken parse(String rawToken) {
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .requireIssuer(issuer)
                .clockSkewSeconds(clockSkewSeconds)
                .build()
                .parseSignedClaims(rawToken)
                .getPayload();

        // exp 与 sub 是可选 claim：JJWT 只校验"有则合法"，不要求存在。
        // 直接 getExpiration().toInstant() 在缺 exp 时是 NPE，而过滤器只 catch
        // JwtException / IllegalArgumentException——NPE 会穿透成 500，
        // 一个残缺令牌就把"凭据无效"变成了"服务端故障"（真实端口复现过）。
        // 缺 sub 更隐蔽：AuthenticatedUser(null, []) 能通过认证，随后所有
        // 授权判断失败，客户端拿到的是 403「权限不足」，看起来像越权而不是坏令牌。
        if (claims.getExpiration() == null) {
            throw new MalformedJwtException("令牌缺少过期时间（exp）");
        }
        String subject = claims.getSubject();
        // 只判 null：实测 JJWT 0.13 在解析阶段就会拒掉 payload 里为空白串的 sub
        // （抛它自己的 MalformedJwtException），走到这里时 sub 要么是 null、要么非空白，
        // 再写 isBlank 判断是一条永远走不到的代码。
        if (subject == null) {
            throw new MalformedJwtException("令牌缺少主体（sub）");
        }

        List<?> rawRoles = claims.get(ROLES_CLAIM, List.class);
        List<String> roles = rawRoles == null ? List.of() : rawRoles.stream().map(String::valueOf).toList();
        return new JwtToken(claims.getSubject(), roles, claims.getExpiration().toInstant(), claims.getId());
    }
}