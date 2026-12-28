package org.asura.jwt.utils;

import org.asura.jwt.constant.JwtConst;
import org.asura.jwt.constant.TokenConst;
import org.asura.jwt.entity.TokenEntity;
import org.asura.jwt.exception.JwtKeyException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import lombok.extern.slf4j.Slf4j;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * RS256 非对称签名工具：私钥签、公钥验。
 * <p>
 * 密钥一律以 Base64 字符串传入（X.509 SubjectPublicKeyInfo / PKCS#8 两种编码），与配置中心的用法一致。
 * 解析失败不再返回 {@code null}，而是抛 {@link JwtKeyException}：返回 null 时调用方基本不会判空，
 * 一路传到 jjwt 里变成 "Key may not be null"，既看不出是密钥配错了，也拦不住有人把它当成"令牌无效"。
 */
@Slf4j
@SuppressWarnings("unused")
public class JJwtRsaUtils {

    /** RSA 密钥长度下限：1024 位已可被分解，2048 位是当前通用最低要求。 */
    private static final int MIN_KEY_SIZE = 2048;

    /** {@link #genRsaKey(int)} 返回 map 的键名：Base64 公钥。 */
    public static final String PUBLIC_KEY = "publicKey";
    /** {@link #genRsaKey(int)} 返回 map 的键名：Base64 私钥。 */
    public static final String PRIVATE_KEY = "privateKey";

    /**
     * 生成一对 4096 位 RSA 密钥。
     *
     * @return {@code publicKey} / {@code privateKey} 两个 Base64 字符串
     */
    public static Map<String, String> genRsaKey() {
        return genRsaKey(4096);
    }

    /**
     * 生成指定长度的 RSA 密钥对。
     * <p>
     * <b>不要给 {@code SecureRandom} 传固定种子</b>。早先的实现是 {@code new SecureRandom(SECRET_KEY.getBytes())}，
     * 在 SHA1PRNG 这类实现上，同一种子必然产出同一对密钥：代码公开 = 签发权公开，签出来的令牌谁都能伪造。
     * 这里用无参构造，由系统熵池播种。
     *
     * @param keySize 密钥位数，不得小于 2048
     * @return {@code publicKey} / {@code privateKey} 两个 Base64 字符串（不再只打 debug 日志、无返回值）
     */
    public static Map<String, String> genRsaKey(int keySize) {
        if (keySize < MIN_KEY_SIZE) {
            throw new IllegalArgumentException("RSA 密钥长度不能小于 " + MIN_KEY_SIZE + " 位：" + keySize);
        }
        KeyPair keyPair = generateKeyPair(keySize);

        Map<String, String> keyMap = new HashMap<>();
        keyMap.put(PUBLIC_KEY, Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded()));
        keyMap.put(PRIVATE_KEY, Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded()));
        // 只记长度与前缀：私钥进日志等于把签发权写进日志文件
        log.info("已生成 {} 位 RSA 密钥对（公钥 {}）", keySize, describe(keyMap.get(PUBLIC_KEY)));
        return Map.copyOf(keyMap);
    }

    /**
     * 按位数生成密钥对。{@code NoSuchAlgorithmException} 在标准 JDK 上走不到（"RSA" 是必备算法），
     * 但它是 checked 异常，不写 catch 就编译不过——所以把取 {@link KeyPairGenerator} 的动作抽成包内可见接缝，
     * 让测试能把这条兜底当成行为来断言，而不是留在"测不到"里。
     */
    private static KeyPair generateKeyPair(int keySize) {
        try {
            KeyPairGenerator generator = newRsaKeyPairGenerator();
            generator.initialize(keySize, new SecureRandom());
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("RSA 密钥生成失败", e);
        }
    }

    /** 取 {@code RSA} 的 {@link KeyPairGenerator}；抽成接缝只为让上面的 catch 可测。 */
    static KeyPairGenerator newRsaKeyPairGenerator() throws NoSuchAlgorithmException {
        return KeyPairGenerator.getInstance("RSA");
    }

    /**
     * 获取 RSAPublicKey
     *
     * @param pubKey base64 编码的 X.509 公钥
     * @throws JwtKeyException 密钥为空、Base64 非法、不是 X.509 结构或不是 RSA 密钥
     */
    public static RSAPublicKey getRSAPublicKey(String pubKey) {
        if (pubKey == null || pubKey.isBlank()) {
            throw new JwtKeyException("RSA 公钥不可用：密钥为空");
        }
        try {
            X509EncodedKeySpec keySpec = new X509EncodedKeySpec(Base64.getDecoder().decode(pubKey));
            return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(keySpec);
        } catch (IllegalArgumentException | GeneralSecurityException | ClassCastException e) {
            log.error("解析 RSA 公钥失败（{}），应为 X.509 SubjectPublicKeyInfo 的 Base64", describe(pubKey), e);
            throw new JwtKeyException("RSA 公钥不可用：" + describe(pubKey), e);
        }
    }

    /**
     * 获取 RSAPrivateKey
     *
     * @param priKey base64 编码的 PKCS#8 私钥
     * @throws JwtKeyException 密钥为空、Base64 非法、不是 PKCS#8 结构或不是 RSA 密钥
     */
    public static RSAPrivateKey getRSAPrivateKey(String priKey) {
        if (priKey == null || priKey.isBlank()) {
            throw new JwtKeyException("RSA 私钥不可用：密钥为空");
        }
        try {
            PKCS8EncodedKeySpec keySpec = new PKCS8EncodedKeySpec(Base64.getDecoder().decode(priKey));
            return (RSAPrivateKey) KeyFactory.getInstance("RSA").generatePrivate(keySpec);
        } catch (IllegalArgumentException | GeneralSecurityException | ClassCastException e) {
            log.error("解析 RSA 私钥失败（{}），应为 PKCS#8 的 Base64；密钥内容不入日志", describe(priKey), e);
            throw new JwtKeyException("RSA 私钥不可用：" + describe(priKey), e);
        }
    }

    /**
     * 用默认有效期签发：{@code iat = now}、{@code exp = now + JwtConst.JWT_TTL}。
     * 与 HS 侧一致——不写 {@code exp} 的令牌等于长期凭证。
     */
    public static String creatJWS(String privateKey, TokenEntity tokenEntity) {
        return creatJWS(privateKey, tokenEntity, Duration.ofMillis(JwtConst.JWT_TTL));
    }

    /**
     * @param ttl 有效期，必须至少 1 秒；{@code null} 表示不写 {@code exp}（永不过期，只该用在明确知道后果的场景）
     * @throws IllegalArgumentException {@code tokenEntity} 缺 {@code userId}，或 {@code ttl} 小于 1 秒
     */
    public static String creatJWS(String privateKey, TokenEntity tokenEntity, Duration ttl) {
        tokenEntity.requireUserId();
        TokenTtl.requireValid(ttl);
        RSAPrivateKey key = getRSAPrivateKey(privateKey);
        Instant now = Instant.now();
        JwtBuilder builder = Jwts.builder()
                .claim(TokenConst.TENANT_ID, tokenEntity.getTenantId())
                .claim(TokenConst.COMPANY_ID, tokenEntity.getCompanyId())
                .claim(TokenConst.USER_ID, tokenEntity.getUserId())
                .claim(TokenConst.LOGIN_UUID, tokenEntity.getLoginUUID())
                .issuer(JwtConst.ISSUER)
                .issuedAt(Date.from(now));
        if (ttl != null) {
            builder.expiration(Date.from(now.plus(ttl)));
        }
        return builder.signWith(key, Jwts.SIG.RS256).compact();
    }

    /**
     * 解析并验签，同时要求 {@code iss} 是本模块的签发人（与 HS 侧一致）。
     *
     * <p>验签失败、{@code iss} 不匹配抛 JwtException；密钥本身不可用抛 {@link JwtKeyException}，
     * 两者要分开处理——前者是 401，后者是 500 + 告警。
     */
    public static Claims readJWS(String publicKey, String jwsString) {
        return Jwts.parser()
                .verifyWith(getRSAPublicKey(publicKey))
                .requireIssuer(JwtConst.ISSUER)
                .build()
                .parseSignedClaims(jwsString)
                .getPayload();
    }

    /**
     * 日志/异常里描述一段密钥材料：只给长度与前缀，绝不输出完整内容。
     * <p>
     * 调用前已判过空值（空密钥在入口就抛了），所以这里不再重复兜空——死分支只会污染覆盖率。
     */
    private static String describe(String key) {
        String normalized = key.strip().replaceAll("\\s", "");
        String prefix = normalized.substring(0, Math.min(6, normalized.length()));
        return String.format(Locale.ROOT, "长度 %d，前缀 %s…", normalized.length(), prefix);
    }
}