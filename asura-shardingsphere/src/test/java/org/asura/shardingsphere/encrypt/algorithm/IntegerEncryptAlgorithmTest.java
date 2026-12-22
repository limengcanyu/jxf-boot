package org.asura.shardingsphere.encrypt.algorithm;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IntegerEncryptAlgorithmTest {

    private final IntegerEncryptAlgorithm algorithm = new IntegerEncryptAlgorithm();

    @Test
    void encryptAndDecryptRoundTrip() {
        assertThat(algorithm.encrypt(100, null)).isEqualTo(4522L);
        assertThat(algorithm.decrypt(4522L, null)).isEqualTo(100L);
    }

    /**
     * 一亿这个量级：{@code int} 算 {@code * 25} 会溢出成负数（密文 -1,794,967,274），
     * 落库看着有值、读出来是另一条数据。用户 ID、订单号尾号常在这个量级。
     */
    @Test
    void largeValuesDoNotOverflow() {
        assertThat(algorithm.encrypt(100_000_000L, null)).isEqualTo(2_500_002_022L);
        assertThat(algorithm.decrypt(2_500_002_022L, null)).isEqualTo(100_000_000L);
    }

    @Test
    void longAndIntegerInputsAreTreatedTheSame() {
        assertThat(algorithm.encrypt(100L, null)).isEqualTo(algorithm.encrypt(100, null));
        assertThat(algorithm.decrypt(algorithm.encrypt(100L, null), null)).isEqualTo(100L);
    }

    /**
     * 密文不满足 (密文 - 2022) % 25 == 0 时说明落库的不是本算法产出的值，
     * 静默返回一个错数比抛错更危险。
     */
    @Test
    void cipherThatIsNotProducedByThisAlgorithmIsRejected() {
        assertThatThrownBy(() -> algorithm.decrypt(4523L, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不是本算法产出的值");
    }

    @Test
    void nonNumericValuesAreLeftUnsupported() {
        assertThat(algorithm.encrypt("100", null)).isNull();
        assertThat(algorithm.decrypt("4522", null)).isNull();
    }

    @Test
    void metadataAndConfigurationDescribeIntegerAlgorithm() {
        assertThat(algorithm.getType()).isEqualTo("INTEGER");
        assertThat(algorithm.getMetaData().isSupportDecrypt()).isTrue();
        assertThat(algorithm.getMetaData().isSupportEquivalentFilter()).isTrue();
        assertThat(algorithm.getMetaData().isSupportLike()).isFalse();
        assertThat(algorithm.toConfiguration().getType()).isEqualTo("INTEGER");
    }
}