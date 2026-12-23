package org.asura.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.IncorrectClaimException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import org.asura.jwt.constant.JwtConst;
import org.asura.jwt.constant.TokenConst;
import org.asura.jwt.entity.TokenEntity;
import org.asura.jwt.utils.JJwtRsaUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * JJwtRsaUtils 的签发/解析往返：密钥以 Base64 字符串传入，与生产配置的用法一致。
 */
class JJwtRsaUtilsTest {

    private static String privateKey;
    private static String publicKey;

    @BeforeAll
    static void generateKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        privateKey = Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded());
        publicKey = Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded());
    }

    private TokenEntity tokenEntity() {
        return TokenEntity.builder()
                .tenantId("tenant-1")
                .companyId("company-1")
                .userId("user-1")
                .loginUUID("login-uuid")
                .build();
    }

    @Test
    @DisplayName("Base64 私钥签发、公钥验签，四个业务字段一致")
    void roundTripTokenEntity() {
        String token = JJwtRsaUtils.creatJWS(privateKey, tokenEntity());

        Claims claims = JJwtRsaUtils.readJWS(publicKey, token);

        assertThat(claims.get(TokenConst.TENANT_ID, String.class)).isEqualTo("tenant-1");
        assertThat(claims.get(TokenConst.COMPANY_ID, String.class)).isEqualTo("company-1");
        assertThat(claims.get(TokenConst.USER_ID, String.class)).isEqualTo("user-1");
        assertThat(claims.get(TokenConst.LOGIN_UUID, String.class)).isEqualTo("login-uuid");
    }

    @Test
    @DisplayName("篡改令牌抛 JwtException，不再返回 null")
    void rejectsTamperedToken() {
        String token = JJwtRsaUtils.creatJWS(privateKey, tokenEntity());

        assertThatThrownBy(() -> JJwtRsaUtils.readJWS(publicKey, token + "x"))
                .isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("默认签发带 iat/exp，有效期就是 JwtConst.JWT_TTL——不再签出永不过期的令牌")
    void defaultSigningWritesExpiration() {
        Claims claims = JJwtRsaUtils.readJWS(publicKey, JJwtRsaUtils.creatJWS(privateKey, tokenEntity()));

        assertThat(claims.getIssuedAt()).isNotNull();
        assertThat(claims.getExpiration()).isNotNull();
        assertThat(claims.getExpiration().getTime() - claims.getIssuedAt().getTime())
                .isEqualTo(JwtConst.JWT_TTL);
    }

    @Test
    @DisplayName("显式传 null ttl 才不写 exp（永不过期必须是一个明确的选择）")
    void nullTtlSkipsExpiration() {
        Claims claims = JJwtRsaUtils.readJWS(publicKey,
                JJwtRsaUtils.creatJWS(privateKey, tokenEntity(), null));

        assertThat(claims.getIssuedAt()).isNotNull();
        assertThat(claims.getExpiration()).isNull();
    }

    @Test
    @DisplayName("签出来的令牌带本模块签发人，iss 与 HS 侧同一个值")
    void issuedTokenCarriesModuleIssuer() {
        Claims claims = JJwtRsaUtils.readJWS(publicKey, JJwtRsaUtils.creatJWS(privateKey, tokenEntity()));

        assertThat(claims.getIssuer()).isEqualTo(JwtConst.ISSUER);
    }

    @Test
    @DisplayName("iss 不是本模块的令牌一律拒：换一把私钥签也一样，不能只看签名")
    void foreignIssuerIsRejected() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair other = generator.generateKeyPair();
        String otherPrivate = Base64.getEncoder().encodeToString(other.getPrivate().getEncoded());
        String foreign = JJwtRsaUtils.creatJWS(otherPrivate, tokenEntity());

        // 换成别人的公钥验，先过的是"签名不匹配"；用同一把公钥验 iss 才会暴露 issuer 问题
        assertThatThrownBy(() -> JJwtRsaUtils.readJWS(publicKey, foreign))
                .isInstanceOf(JwtException.class);

        // 直接篡改 iss 但用同一把私钥重签：签名是对的，只有 iss 不对
        String wrongIssuer = Jwts.builder()
                .claim(TokenConst.USER_ID, "user-1")
                .issuer("another-service")
                .signWith(other.getPrivate(), Jwts.SIG.RS256)
                .compact();
        String otherPublic = Base64.getEncoder().encodeToString(other.getPublic().getEncoded());
        assertThatThrownBy(() -> JJwtRsaUtils.readJWS(otherPublic, wrongIssuer))
                .isInstanceOf(IncorrectClaimException.class)
                .hasMessageContaining("iss");
    }

    @Test
    @DisplayName("负 ttl 与 HS 侧同一口径：签发入口直接拒绝")
    void negativeTtlIsRejected() {
        assertThatThrownBy(() -> JJwtRsaUtils.creatJWS(privateKey, tokenEntity(), Duration.ofSeconds(-5)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("令牌有效期必须至少 1000ms");
    }

    @Test
    @DisplayName("缺 userId 不签发")
    void missingUserIdIsRejected() {
        TokenEntity noUser = TokenEntity.builder().loginUUID("login-uuid").build();

        assertThatThrownBy(() -> JJwtRsaUtils.creatJWS(privateKey, noUser))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("userId 不能为空");
    }

    @Test
    @DisplayName("校验先于密钥解析：密钥是坏的、实体也缺 userId 时，报的是实体问题")
    void entityCheckedBeforeKeyParsing() {
        assertThatThrownBy(() -> JJwtRsaUtils.creatJWS("not-a-key", TokenEntity.builder().build()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("userId 不能为空");
    }
}
