package org.asura.jwt.utils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;

import org.asura.jwt.entity.TokenEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * RSA 工具的异常路径与密钥生成。
 *
 * <p>两个 {@code getRSAXxxKey} 的 catch 分支把异常吞掉后返回 null，是本模块最危险的地方：
 * 调用方拿到 null 继续往 JJWT 里传，报错信息已经和"密钥格式不对"毫无关系。所以既断言返回 null，
 * 也断言下游确实抛异常——绝不会静默签发或静默放行。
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
    @DisplayName("getRSAPublicKey 读到非法公钥时返回 null，不抛")
    void returnsNullForBadPublicKey() {
        assertThat(JJwtRsaUtils.getRSAPublicKey(NOT_A_KEY)).isNull();
    }

    @Test
    @DisplayName("getRSAPrivateKey 读到非法私钥时返回 null，不抛")
    void returnsNullForBadPrivateKey() {
        assertThat(JJwtRsaUtils.getRSAPrivateKey(NOT_A_KEY)).isNull();
    }

    @Test
    @DisplayName("公钥为空时 readJWS 直接抛 IllegalArgumentException，不会当匿名放行")
    void readJwsFailsWhenPublicKeyUnusable() {
        assertThatThrownBy(() -> JJwtRsaUtils.readJWS(NOT_A_KEY, "any.token.value"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("私钥为空时 creatJWS 直接抛 IllegalArgumentException，不会签出无签名令牌")
    void createJwsFailsWhenPrivateKeyUnusable() {
        TokenEntity entity = TokenEntity.builder().userId("user-1").build();

        assertThatThrownBy(() -> JJwtRsaUtils.creatJWS(NOT_A_KEY, entity))
                .isInstanceOf(IllegalArgumentException.class);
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
    @DisplayName("genRsaKey 生成 4096 位密钥对不抛异常（只有 debug 日志，无返回值）")
    void generatesRsaKeyWithoutThrowing() {
        assertThatCode(JJwtRsaUtils::genRsaKey).doesNotThrowAnyException();
    }
}