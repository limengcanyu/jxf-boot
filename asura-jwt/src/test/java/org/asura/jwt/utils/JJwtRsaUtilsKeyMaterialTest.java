package org.asura.jwt.utils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;
import java.util.Map;

import org.asura.jwt.entity.TokenEntity;
import org.asura.jwt.exception.JwtKeyException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * RSA 工具的异常路径与密钥生成。
 *
 * <p>早先两个 {@code getRSAXxxKey} 把异常吞掉后返回 null：调用方拿到 null 继续往 JJWT 里传，
 * 报错信息已经和"密钥格式不对"毫无关系，鉴权过滤器还会把它当成"令牌无效"静默降级成匿名。
 * 现在一律抛 {@link JwtKeyException}——它继承 {@code IllegalStateException} 而不是 {@code JwtException}，
 * "服务端配错了"与"客户端令牌不对"在类型上就能分开。
 */
class JJwtRsaUtilsKeyMaterialTest {

    /** 合法 Base64、但不是合法 RSA 密钥：能过 Base64 解码，卡在 KeyFactory。 */
    private static final String NOT_A_KEY =
            Base64.getEncoder().encodeToString("not-a-rsa-key".getBytes(StandardCharsets.UTF_8));

    @Test
    @DisplayName("默认构造器可用")
    void isInstantiable() {
        assertThat(new JJwtRsaUtils()).isNotNull();
    }

    @Test
    @DisplayName("非法公钥抛 JwtKeyException，不再返回 null")
    void rejectsBadPublicKey() {
        assertThatThrownBy(() -> JJwtRsaUtils.getRSAPublicKey(NOT_A_KEY))
                .isInstanceOf(JwtKeyException.class)
                .hasMessageContaining("RSA 公钥不可用");
    }

    @Test
    @DisplayName("非法私钥抛 JwtKeyException，且异常消息里不含密钥内容")
    void rejectsBadPrivateKey() {
        assertThatThrownBy(() -> JJwtRsaUtils.getRSAPrivateKey(NOT_A_KEY))
                .isInstanceOf(JwtKeyException.class)
                .hasMessageContaining("RSA 私钥不可用")
                // 只给长度与前缀，完整材料不进异常消息（也就不会进日志）
                .hasMessageNotContaining(NOT_A_KEY)
                // 但"给了多少、开头长什么样"必须留在消息里：只留一句"不可用"，排查时
                // 分不清是粘错了字段、还是把整段 PEM 连同头尾一起贴进来了
                .hasMessageContaining("长度 " + NOT_A_KEY.length())
                .hasMessageContaining("前缀 " + NOT_A_KEY.substring(0, 6) + "…");
    }

    @Test
    @DisplayName("空/空白密钥直接判为不可用，不走 Base64 解码")
    void rejectsEmptyKey() {
        assertThatThrownBy(() -> JJwtRsaUtils.getRSAPublicKey(null))
                .isInstanceOf(JwtKeyException.class)
                .hasMessageContaining("密钥为空");
        assertThatThrownBy(() -> JJwtRsaUtils.getRSAPublicKey("   "))
                .isInstanceOf(JwtKeyException.class)
                .hasMessageContaining("密钥为空");
        assertThatThrownBy(() -> JJwtRsaUtils.getRSAPrivateKey(null))
                .isInstanceOf(JwtKeyException.class)
                .hasMessageContaining("密钥为空");
        assertThatThrownBy(() -> JJwtRsaUtils.getRSAPrivateKey("   "))
                .isInstanceOf(JwtKeyException.class)
                .hasMessageContaining("密钥为空");
    }

    @Test
    @DisplayName("不是 RSA 的密钥（EC）同样判为不可用，不会被强转崩成 ClassCastException")
    void rejectsNonRsaKey() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(256);
        KeyPair ecKeyPair = generator.generateKeyPair();
        String ecPublic = Base64.getEncoder().encodeToString(ecKeyPair.getPublic().getEncoded());

        assertThatThrownBy(() -> JJwtRsaUtils.getRSAPublicKey(ecPublic))
                .isInstanceOf(JwtKeyException.class);
    }

    @Test
    @DisplayName("公钥不可用时 readJWS 抛 JwtKeyException，不会当匿名放行")
    void readJwsFailsWhenPublicKeyUnusable() {
        assertThatThrownBy(() -> JJwtRsaUtils.readJWS(NOT_A_KEY, "any.token.value"))
                .isInstanceOf(JwtKeyException.class);
    }

    @Test
    @DisplayName("私钥不可用时 creatJWS 抛 JwtKeyException，不会签出无签名令牌")
    void createJwsFailsWhenPrivateKeyUnusable() {
        TokenEntity entity = TokenEntity.builder().userId("user-1").build();

        assertThatThrownBy(() -> JJwtRsaUtils.creatJWS(NOT_A_KEY, entity))
                .isInstanceOf(JwtKeyException.class);
    }

    @Test
    @DisplayName("合法密钥解析成对应类型的 RSAPublicKey / RSAPrivateKey，模数一致")
    void parsesValidKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        String privateKey = Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded());
        String publicKey = Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded());

        RSAPublicKey parsedPublic = JJwtRsaUtils.getRSAPublicKey(publicKey);
        RSAPrivateKey parsedPrivate = JJwtRsaUtils.getRSAPrivateKey(privateKey);

        assertThat(parsedPublic).isNotNull();
        assertThat(parsedPrivate).isNotNull();
        assertThat(parsedPublic.getModulus()).isEqualTo(parsedPrivate.getModulus());
    }

    @Test
    @DisplayName("genRsaKey 返回公私钥（不再只打日志），2048 位即满足下限")
    void generatesRsaKeyPair() {
        Map<String, String> keyMap = JJwtRsaUtils.genRsaKey(2048);

        assertThat(keyMap).containsOnlyKeys(JJwtRsaUtils.PUBLIC_KEY, JJwtRsaUtils.PRIVATE_KEY);
        assertThat(JJwtRsaUtils.getRSAPublicKey(keyMap.get(JJwtRsaUtils.PUBLIC_KEY)).getModulus())
                .isEqualTo(JJwtRsaUtils.getRSAPrivateKey(keyMap.get(JJwtRsaUtils.PRIVATE_KEY)).getModulus());
    }

    @Test
    @DisplayName("每次生成的密钥对不同——固定种子的 SecureRandom 会让两把密钥一模一样")
    void generatesDistinctKeyPairs() {
        Map<String, String> first = JJwtRsaUtils.genRsaKey(2048);
        Map<String, String> second = JJwtRsaUtils.genRsaKey(2048);

        assertThat(first.get(JJwtRsaUtils.PRIVATE_KEY)).isNotEqualTo(second.get(JJwtRsaUtils.PRIVATE_KEY));
    }

    @Test
    @DisplayName("无参 genRsaKey 生成 4096 位密钥对")
    void generatesDefaultKeyPair() {
        Map<String, String> keyMap = JJwtRsaUtils.genRsaKey();

        assertThat(JJwtRsaUtils.getRSAPrivateKey(keyMap.get(JJwtRsaUtils.PRIVATE_KEY)).getModulus()
                .bitLength()).isEqualTo(4096);
    }

    @Test
    @DisplayName("密钥长度低于 2048 位直接拒绝，不签出一个可被分解的密钥")
    void rejectsWeakKeySize() {
        assertThatThrownBy(() -> JJwtRsaUtils.genRsaKey(1024))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不能小于 2048 位");
    }
}