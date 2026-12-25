package org.asura.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.IncorrectClaimException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.MissingClaimException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.SignatureException;
import org.asura.jwt.constant.JwtConst;
import org.asura.jwt.constant.TokenConst;
import org.asura.jwt.entity.TokenEntity;
import org.asura.jwt.utils.JJwtHsUtils;
import org.asura.jwt.utils.JwtUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * JJwtHsUtils 的签发/解析往返。
 */
class JJwtHsUtilsTest {

    private TokenEntity tokenEntity() {
        return TokenEntity.builder()
                .tenantId("tenant-1")
                .companyId("company-1")
                .userId("user-1")
                .loginUUID("login-uuid")
                .build();
    }

    @Test
    @DisplayName("TokenEntity 签发后能原样解析出四个业务字段")
    void roundTripTokenEntity() {
        Claims claims = JJwtHsUtils.readJWS(JJwtHsUtils.creatJWS(tokenEntity()));

        assertThat(claims.get(TokenConst.TENANT_ID, String.class)).isEqualTo("tenant-1");
        assertThat(claims.get(TokenConst.COMPANY_ID, String.class)).isEqualTo("company-1");
        assertThat(claims.get(TokenConst.USER_ID, String.class)).isEqualTo("user-1");
        assertThat(claims.get(TokenConst.LOGIN_UUID, String.class)).isEqualTo("login-uuid");
    }

    @Test
    @DisplayName("已有 Claims 签发后能解析出相同内容")
    void roundTripClaims() {
        Claims source = Jwts.claims().subject("alice").add("hello", "world").build();

        Claims parsed = JJwtHsUtils.readJWS(JJwtHsUtils.creatJWS(source));

        assertThat(parsed.getSubject()).isEqualTo("alice");
        assertThat(parsed.get("hello", String.class)).isEqualTo("world");
    }

    @Test
    @DisplayName("篡改令牌抛 JwtException，不再返回 null")
    void rejectsTamperedToken() {
        String token = JJwtHsUtils.creatJWS(tokenEntity());

        assertThatThrownBy(() -> JJwtHsUtils.readJWS(token + "x"))
                .isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("过期令牌抛 ExpiredJwtException")
    void rejectsExpiredToken() {
        String token = Jwts.builder()
                .subject("alice")
                .expiration(Date.from(Instant.now().minusSeconds(60)))
                .signWith(JJwtHsUtils.getSecretKey(), Jwts.SIG.HS256)
                .compact();

        assertThatThrownBy(() -> JJwtHsUtils.readJWS(token))
                .isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    @DisplayName("换了密钥签的令牌验不过——密钥不能被替换成任意串")
    void rejectsTokenSignedWithAnotherKey() {
        SecretKey otherKey = Keys.hmacShaKeyFor(
                "AnotherSecretKeyAnotherSecretKeyAnotherSecretKey".getBytes(StandardCharsets.UTF_8));
        String token = Jwts.builder()
                .claim(TokenConst.USER_ID, "user-1")
                .signWith(otherKey, Jwts.SIG.HS256)
                .compact();

        assertThatThrownBy(() -> JJwtHsUtils.readJWS(token))
                .isInstanceOf(SignatureException.class);
    }

    @Test
    @DisplayName("RS256 令牌送到 HS256 解析器被拒（算法混淆防护）")
    void rejectsRsaToken() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        String token = Jwts.builder()
                .claim(TokenConst.USER_ID, "user-1")
                .signWith(keyPair.getPrivate(), Jwts.SIG.RS256)
                .compact();

        assertThatThrownBy(() -> JJwtHsUtils.readJWS(token))
                .isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("默认签发带 iat/exp，有效期就是 JwtConst.JWT_TTL——不再签出永不过期的令牌")
    void defaultSigningWritesExpiration() {
        Claims claims = JJwtHsUtils.readJWS(JJwtHsUtils.creatJWS(tokenEntity()));

        assertThat(claims.getIssuedAt()).isNotNull();
        assertThat(claims.getExpiration()).isNotNull();
        assertThat(claims.getExpiration().getTime() - claims.getIssuedAt().getTime())
                .isEqualTo(JwtConst.JWT_TTL);
    }

    @Test
    @DisplayName("显式传 null ttl 才不写 exp：永不过期必须是明确选择，不是默认行为")
    void nullTtlSkipsExpiration() {
        Claims claims = JJwtHsUtils.readJWS(JJwtHsUtils.creatJWS(tokenEntity(), null));

        assertThat(claims.getIssuedAt()).isNotNull();
        assertThat(claims.getExpiration()).isNull();
    }

    @Test
    @DisplayName("负 ttl 在签发入口就被拒：签一张当场过期的令牌不如直接报错")
    void negativeTtlIsRejected() {
        assertThatThrownBy(() -> JJwtHsUtils.creatJWS(tokenEntity(), Duration.ofSeconds(-5)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("令牌有效期必须至少 1000ms");
    }

    @Test
    @DisplayName("ttl=0 同样被拒（即签即过期的令牌没有任何用处）")
    void zeroTtlIsRejected() {
        assertThatThrownBy(() -> JJwtHsUtils.creatJWS(tokenEntity(), Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("1 秒是最短可用有效期，可以签发")
    void oneSecondTtlIsAccepted() {
        Claims claims = JJwtHsUtils.readJWS(JJwtHsUtils.creatJWS(tokenEntity(), Duration.ofSeconds(1)));

        assertThat(claims.getExpiration().getTime() - claims.getIssuedAt().getTime()).isEqualTo(1000L);
    }

    @Test
    @DisplayName("缺 userId 不签发：令牌里没有主体，验签能过但做不了授权")
    void signingWithoutUserIdIsRejected() {
        TokenEntity noUser = TokenEntity.builder().tenantId("tenant-1").build();

        assertThatThrownBy(() -> JJwtHsUtils.creatJWS(noUser))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("userId 不能为空");
    }

    @Test
    @DisplayName("空白的 userId 也算缺失")
    void signingWithBlankUserIdIsRejected() {
        TokenEntity blankUser = TokenEntity.builder().userId("   ").build();

        assertThatThrownBy(() -> JJwtHsUtils.creatJWS(blankUser))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("只给 userId 也能签发，其余 claim 缺失时不会写进令牌（读回来是 null，不报错）")
    void missingOptionalClaimsAreSimplyAbsent() {
        Claims claims = JJwtHsUtils.readJWS(
                JJwtHsUtils.creatJWS(TokenEntity.builder().userId("user-1").build()));

        assertThat(claims.get(TokenConst.USER_ID, String.class)).isEqualTo("user-1");
        assertThat(claims.get(TokenConst.TENANT_ID, String.class)).isNull();
        assertThat(claims).containsKeys("iat", "exp", "iss");
        // iss 由模块统一写入，所以只有 userId 时也是四个声明（iat / exp / iss / user_id）
        assertThat(claims.size()).isEqualTo(4);
    }

    @Test
    @DisplayName("签出来的令牌带本模块的签发人，旧写法 parseJWT(jwt, issuer) 能直接验证")
    void issuedTokenCarriesModuleIssuer() {
        String token = JJwtHsUtils.creatJWS(tokenEntity(), Duration.ofMinutes(5));

        assertThat(JJwtHsUtils.readJWS(token).getIssuer()).isEqualTo(JwtConst.ISSUER);
        // 修之前这里抛 MissingClaimException：新写法不写 iss，而 README 推荐的校验方式要求 iss，
        // 等于"模块自己签的令牌走不通模块自己推荐的验证路径"
        assertThat(JwtUtils.parseJWT(token, JwtConst.ISSUER).get(TokenConst.USER_ID, String.class))
                .isEqualTo("user-1");
    }

    @Test
    @DisplayName("别的服务用同一把密钥签的令牌（iss 不同）必须被拒，不能只看签名")
    void foreignIssuerIsRejected() {
        SecretKey sharedKey = JJwtHsUtils.getSecretKey();
        String foreign = Jwts.builder()
                .subject("alice")
                .issuer("another-service")
                .signWith(sharedKey, Jwts.SIG.HS256)
                .compact();

        assertThatThrownBy(() -> JJwtHsUtils.readJWS(foreign))
                .isInstanceOf(IncorrectClaimException.class)
                .hasMessageContaining("iss");
    }

    @Test
    @DisplayName("连 iss 都没有的令牌同样被拒：缺声明不等于跳过校验")
    void missingIssuerIsRejected() {
        String noIssuer = Jwts.builder()
                .subject("alice")
                .signWith(JJwtHsUtils.getSecretKey(), Jwts.SIG.HS256)
                .compact();

        assertThatThrownBy(() -> JJwtHsUtils.readJWS(noIssuer))
                .isInstanceOf(MissingClaimException.class);
    }

    @Test
    @DisplayName("creatJWS(Claims) 也统一写模块签发人：调用方自带的 iss 会被覆盖")
    void claimsOverloadOverridesIssuer() {
        String token = JJwtHsUtils.creatJWS(Jwts.claims().subject("alice").issuer("caller").build());

        assertThat(JJwtHsUtils.readJWS(token).getIssuer()).isEqualTo(JwtConst.ISSUER);
    }

    @Test
    @DisplayName("creatJWS(Claims) 默认补 iat 与 exp：这个重载早先签出来是永不过期令牌")
    void claimsOverloadWritesDefaultExpiration() {
        Claims claims = JJwtHsUtils.readJWS(JJwtHsUtils.creatJWS(Jwts.claims().subject("alice").build()));

        assertThat(claims.getIssuedAt()).isNotNull();
        assertThat(claims.getExpiration()).isNotNull();
        // 默认有效期就是 JwtConst.JWT_TTL，允许一点执行耗时
        long ttlMillis = claims.getExpiration().getTime() - claims.getIssuedAt().getTime();
        assertThat(ttlMillis).isEqualTo(JwtConst.JWT_TTL);
    }

    @Test
    @DisplayName("creatJWS(Claims) 保留调用方自带的 exp，不被默认值覆盖")
    void claimsOverloadKeepsCallerExpiration() {
        Date explicit = Date.from(Instant.now().plus(Duration.ofMinutes(30)));
        Claims source = Jwts.claims().subject("alice").expiration(explicit).build();

        Claims claims = JJwtHsUtils.readJWS(JJwtHsUtils.creatJWS(source));

        // JWT 的 exp 是秒级 NumericDate，毫秒部分会被截掉——这是格式本身的约束，不是实现丢精度
        assertThat(claims.getExpiration().toInstant())
                .isEqualTo(explicit.toInstant().truncatedTo(ChronoUnit.SECONDS));
    }

    @Test
    @DisplayName("creatJWS(Claims, null) 不补 exp（显式选择永不过期），但仍写 iat")
    void claimsOverloadWithNullTtlSkipsExpiration() {
        Claims claims = JJwtHsUtils.readJWS(
                JJwtHsUtils.creatJWS(Jwts.claims().subject("alice").build(), null));

        assertThat(claims.getIssuedAt()).isNotNull();
        assertThat(claims.getExpiration()).isNull();
    }

    @Test
    @DisplayName("creatJWS(Claims) 保留调用方自带的 iat，不被 now 覆盖")
    void claimsOverloadKeepsCallerIssuedAt() {
        Date explicit = Date.from(Instant.now().minus(Duration.ofHours(1)));
        Claims source = Jwts.claims().subject("alice").issuedAt(explicit).build();

        Claims claims = JJwtHsUtils.readJWS(JJwtHsUtils.creatJWS(source));

        assertThat(claims.getIssuedAt().toInstant())
                .isEqualTo(explicit.toInstant().truncatedTo(ChronoUnit.SECONDS));
    }

    @Test
    @DisplayName("creatJWS(Claims, 小于 1 秒) 直接拒绝，与 TokenEntity 重载同一把尺子")
    void claimsOverloadRejectsTooShortTtl() {
        Claims source = Jwts.claims().subject("alice").build();

        assertThatThrownBy(() -> JJwtHsUtils.creatJWS(source, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("至少");
    }

    @Test
    @DisplayName("自定义密钥：同密钥能验通，换默认密钥验不过")
    void customSecretIsIsolatedFromBuiltInKey() {
        String custom = "custom-secret-for-testing-0123456789abcdef";
        String token = JJwtHsUtils.creatJWS(tokenEntity(), Duration.ofMinutes(5), custom);

        assertThat(JJwtHsUtils.readJWS(token, custom).get("user_id", String.class)).isEqualTo("user-1");
        assertThatThrownBy(() -> JJwtHsUtils.readJWS(token))
                .isInstanceOf(SignatureException.class);
    }

    @Test
    @DisplayName("密钥不足 32 字节时在签发前就拒绝，而不是交给 jjwt 抛 WeakKeyException")
    void shortSecretIsRejectedBeforeSigning() {
        assertThatThrownBy(() -> JJwtHsUtils.getSecretKey("too-short"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("32 字节");
    }

    @Test
    @DisplayName("32 字节是闭区间下界：恰好 32 字节合法、31 字节拒，且签发验签都能走通")
    void thirtyTwoBytesIsTheInclusiveLowerBound() {
        String exact32 = "0123456789abcdef0123456789abcdef";
        assertThat(exact32.getBytes(StandardCharsets.UTF_8)).hasSize(32);
        assertThat(JJwtHsUtils.getSecretKey(exact32).getEncoded()).hasSize(32);

        String token = JJwtHsUtils.creatJWS(tokenEntity(), Duration.ofMinutes(5), exact32);
        assertThat(JJwtHsUtils.readJWS(token, exact32).get("user_id", String.class)).isEqualTo("user-1");

        String only31 = "0123456789abcdef0123456789abcde";
        assertThat(only31.getBytes(StandardCharsets.UTF_8)).hasSize(31);
        assertThatThrownBy(() -> JJwtHsUtils.getSecretKey(only31))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("当前 31 字节");
    }

    @Test
    @DisplayName("按 UTF-8 字节算长度，不是按字符数：16 个汉字只有 16 个字符但 48 字节，应当放行")
    void lengthIsCountedInUtf8BytesNotChars() {
        String cjk = "密钥密钥密钥密钥密钥密钥密钥密钥";

        assertThat(cjk).hasSize(16);
        assertThat(cjk.getBytes(StandardCharsets.UTF_8)).hasSize(48);
        assertThat(JJwtHsUtils.getSecretKey(cjk).getEncoded()).hasSize(48);
    }

    @Test
    @DisplayName("空密钥与空白密钥都拒绝")
    void blankSecretIsRejected() {
        assertThatThrownBy(() -> JJwtHsUtils.getSecretKey((String) null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不能为空");
        assertThatThrownBy(() -> JJwtHsUtils.getSecretKey("   "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不能为空");
    }
}
