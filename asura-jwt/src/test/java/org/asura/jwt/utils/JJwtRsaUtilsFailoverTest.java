package org.asura.jwt.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.security.NoSuchAlgorithmException;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockStatic;

/**
 * {@link JJwtRsaUtils} 里"正常 JDK 走不到"的兜底分支：{@code KeyPairGenerator.getInstance("RSA")} 抛
 * {@link NoSuchAlgorithmException}。放在 {@code utils} 包下，是因为被测接缝 {@code newRsaKeyPairGenerator()}
 * 是包内可见的——它故意不对外暴露，只给测试开一道缝。
 */
class JJwtRsaUtilsFailoverTest {

    @Test
    @DisplayName("RSA 算法拿不到时包成 IllegalStateException 并保留 cause")
    void rsaAlgorithmMissingIsWrapped() throws Exception {
        NoSuchAlgorithmException cause = new NoSuchAlgorithmException("RSA not available");

        try (MockedStatic<JJwtRsaUtils> utils = mockStatic(JJwtRsaUtils.class, CALLS_REAL_METHODS)) {
            utils.when(JJwtRsaUtils::newRsaKeyPairGenerator).thenThrow(cause);

            assertThatThrownBy(() -> JJwtRsaUtils.genRsaKey(2048))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("RSA 密钥生成失败")
                    .hasCause(cause);
        }
    }
}