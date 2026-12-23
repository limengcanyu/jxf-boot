package org.asura.jwt.utils;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;

import javax.crypto.SecretKey;
import java.util.Date;

/**
 * 旧版一站式签发/解析工具（保留兼容）。
 *
 * <p>两点要知道：
 * <ul>
 *   <li><b>不再往令牌里塞固定的示例身份</b>。早先这里硬编码了
 *       {@code uid=123456 / user_name=admin / nick_name=X-rapido} 三个 claim，结果是<b>每一个</b>
 *       用它签出来的令牌都声称自己是 admin；示例接进真实系统后，按 {@code user_name} 判权限的地方
 *       对所有令牌都放行。业务声明应当由调用方自己给出，工具不接受"模板身份"。</li>
 *   <li><b>解析默认不校验 issuer</b>。签发时让传 {@code issuer}，解析却只看签名——只要密钥相同，
 *      别的服务（或拿到密钥的人）签的令牌同样能过。多服务共用一个 secret 时请用
 *       {@link #parseJWT(String, String)} 显式指定期望的签发人。</li>
 * </ul>
 *
 * <p>{@code ttlMillis} 的语义是"小于 0 就不写 {@code exp}"（永不过期），传 0 会写一个等于
 * {@code iat} 的 {@code exp}（即签即过期）。这两种都不是加密强度问题，而是调用方单位写错时
 * 最容易落到的地方；需要"必须有效"的语义请用 {@link JJwtHsUtils#creatJWS(
 * org.asura.jwt.entity.TokenEntity, java.time.Duration)}，那条路径对 {@code ttl} 有下限校验。
 */
public class JwtUtils {

    /**
     * 由字符串生成加密key
     *
     * @return 与 {@link JJwtHsUtils} 共用的同一套密钥派生
     */
    public static SecretKey getSecretKey() {
        // 与 JJwtHsUtils 共用同一套密钥派生，避免两处实现各写一遍导致行为不一致
        return JJwtHsUtils.getSecretKey();
    }

    public static String createJWT(String id, String issuer, String subject, long ttlMillis) {
        if (issuer == null || issuer.isBlank()) {
            // 与 parseJWT(jwt, expectedIssuer) 的入参校验对齐：那边拒绝空期望值，这边就必须拒绝空签发人，
            // 否则签出来的令牌没有 iss，走 requireIssuer 的验证路径必然抛 MissingClaimException
            throw new IllegalArgumentException(
                    "issuer 不能为空：签的时候不写，带期望签发人的解析（parseJWT(jwt, expectedIssuer)）必然失败");
        }
        // 指定签名的时候使用的签名算法，也就是header那部分，jjwt已经将这部分内容封装好了。
        SignatureAlgorithm signatureAlgorithm = SignatureAlgorithm.HS256;

        // 生成JWT的时间
        long nowMillis = System.currentTimeMillis();
        Date now = new Date(nowMillis);

        // 生成签名的时候使用的秘钥secret，切记这个秘钥不能外露哦。它就是你服务端的私钥，在任何场景都不应该流露出去。
        // 一旦客户端得知这个secret, 那就意味着客户端是可以自我签发jwt了。
        SecretKey key = getSecretKey();

        // 下面就是在为payload添加各种标准声明了
        JwtBuilder builder = Jwts.builder()
                .setId(id)                          // 设置jti(JWT ID)：是JWT的唯一标识，根据业务需要，这个可以设置为一个不重复的值，主要用来作为一次性token,从而回避重放攻击。
                .setIssuedAt(now)                   // iat: jwt的签发时间
                .setIssuer(issuer)                  // issuer：jwt签发人
                .setSubject(subject)                // sub(Subject)：代表这个JWT的主体，即它的所有人
                .signWith(key, signatureAlgorithm); // 设置签名使用的签名算法和签名使用的秘钥

        // 设置过期时间
        if (ttlMillis >= 0) {
            long expMillis = nowMillis + ttlMillis;
            Date exp = new Date(expMillis);
            builder.setExpiration(exp);
        }

        return builder.compact();
    }

    /**
     * 解析并验签，<b>不校验 issuer</b>。多服务共用密钥时不要用这个重载。
     */
    public static Claims parseJWT(String jwt) {
        SecretKey key = getSecretKey();  //签名秘钥，和生成的签名的秘钥一模一样

        return Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(jwt)
                .getPayload();
    }

    /**
     * 解析并验签，同时要求 {@code iss} 与期望值逐字相同。
     *
     * @param jwt            令牌
     * @param expectedIssuer 期望的签发人，例如 {@link org.asura.jwt.constant.JwtConst#ISSUER}
     * @throws io.jsonwebtoken.IncorrectClaimException {@code iss} 缺失或不匹配
     */
    public static Claims parseJWT(String jwt, String expectedIssuer) {
        if (expectedIssuer == null || expectedIssuer.isBlank()) {
            throw new IllegalArgumentException("expectedIssuer 不能为空：想跳过校验请用 parseJWT(String)");
        }
        return Jwts.parser()
                .verifyWith(getSecretKey())
                .requireIssuer(expectedIssuer)
                .build()
                .parseSignedClaims(jwt)
                .getPayload();
    }
}