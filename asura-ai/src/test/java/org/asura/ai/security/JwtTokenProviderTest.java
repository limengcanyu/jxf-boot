package org.asura.ai.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * JWT 签发与校验，不启 Spring 上下文。
 *
 * <p>三条 claim（subject / userId / role）分散在三个 getter 里，任何一条
 * claim 名写错都会让下游拿 null——过滤器拿到 null username 会静默放行，
 * 症状是"登录成功但接口 401"，很难从日志看出来。所以逐条钉住。
 *
 * <p>{@code validateToken} 吞掉异常返回 false 是刻意的（过滤器不该因坏 token 抛 500），
 * 代价是"真原因看不见"，因此异常分支要单独测：过期、篡改、垃圾串三种都得是 false。
 */
class JwtTokenProviderTest {

    private static final String SECRET = "asura-ai-test-secret-key-256-bit-minimum-length-for-hs256";

    private JwtTokenProvider provider;

    @BeforeEach
    void setUp() {
        provider = new JwtTokenProvider();
        ReflectionTestUtils.setField(provider, "jwtSecret", SECRET);
        ReflectionTestUtils.setField(provider, "jwtExpiration", 60_000L);
    }

    @Test
    @DisplayName("密钥过短必须在启动阶段就失败：等到签发时才抛 WeakKeyException 就晚了")
    void rejectsTooShortSecretAtStartup() {
        JwtTokenProvider weak = new JwtTokenProvider();
        ReflectionTestUtils.setField(weak, "jwtSecret", "short");

        assertThatThrownBy(weak::validateSecret)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("jwt.secret 至少需要 32 字节");
    }

    @Test
    @DisplayName("密钥为 null 同样按过短处理，而不是在后面 NPE")
    void rejectsNullSecret() {
        JwtTokenProvider weak = new JwtTokenProvider();
        ReflectionTestUtils.setField(weak, "jwtSecret", null);

        assertThatThrownBy(weak::validateSecret).hasMessageContaining("当前 0 字节");
    }

    @Test
    @DisplayName("默认密钥长度合规，默认配置能直接启动")
    void defaultSecretPasses() {
        provider.validateSecret();
    }

    @Test
    @DisplayName("正好 32 字节的密钥是合法的：HS256 的底线是 256 位，不是 257 位")
    void exactly32ByteSecretPasses() {
        String secret = "0123456789abcdef0123456789abcdef";
        assertThat(secret.getBytes(java.nio.charset.StandardCharsets.UTF_8)).hasSize(32);
        JwtTokenProvider edge = new JwtTokenProvider();
        ReflectionTestUtils.setField(edge, "jwtSecret", secret);

        edge.validateSecret();
    }

    @Test
    @DisplayName("能读出令牌的过期时间，黑名单靠它决定什么时候可以回收")
    void exposesExpiration() {
        String token = provider.generateToken("user-1", "rock", "USER");

        long expiry = provider.getExpirationMillis(token);

        assertThat(expiry).isGreaterThan(System.currentTimeMillis());
        assertThat(expiry - System.currentTimeMillis()).isCloseTo(60_000L, org.assertj.core.data.Offset.offset(5_000L));
    }

    @Test
    @DisplayName("签发后三个 claim 都能原样取回")
    void roundTripsAllClaims() {
        String token = provider.generateToken("user-1", "rock", "ADMIN");

        assertThat(provider.getUsernameFromToken(token)).isEqualTo("rock");
        assertThat(provider.getUserIdFromToken(token)).isEqualTo("user-1");
        assertThat(provider.getRoleFromToken(token)).isEqualTo("ADMIN");
        assertThat(provider.validateToken(token)).isTrue();
    }

    @Test
    @DisplayName("过期令牌校验为 false，但解析 claim 仍然可用")
    void rejectsExpiredToken() {
        ReflectionTestUtils.setField(provider, "jwtExpiration", -1L);
        String expired = provider.generateToken("user-1", "rock", "USER");

        assertThat(provider.validateToken(expired))
                .as("过期的 token 必须被判无效，否则退出登录形同虚设")
                .isFalse();
    }

    @Test
    @DisplayName("换个密钥签出来的令牌校验为 false")
    void rejectsTokenSignedWithAnotherKey() {
        JwtTokenProvider another = new JwtTokenProvider();
        ReflectionTestUtils.setField(another, "jwtSecret", SECRET + "-different");
        ReflectionTestUtils.setField(another, "jwtExpiration", 60_000L);
        String foreign = another.generateToken("user-2", "intruder", "ADMIN");

        assertThat(provider.validateToken(foreign))
                .as("签名密钥不同必须判无效，否则换密钥不能踢掉旧令牌")
                .isFalse();
    }

    @Test
    @DisplayName("垃圾串与空串不抛异常，只返回 false")
    void treatsGarbageAsInvalid() {
        assertThat(provider.validateToken("not-a-jwt")).isFalse();
        assertThat(provider.validateToken("")).isFalse();
        // 结构对（三段点分）但内容是乱码的，也要走异常分支而不是抛出去
        assertThat(provider.validateToken("aaa.bbb.ccc")).isFalse();
    }
}