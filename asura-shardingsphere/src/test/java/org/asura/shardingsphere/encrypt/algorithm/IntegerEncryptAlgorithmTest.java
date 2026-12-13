package org.asura.shardingsphere.encrypt.algorithm;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class IntegerEncryptAlgorithmTest {

    private final IntegerEncryptAlgorithm algorithm = new IntegerEncryptAlgorithm();

    @Test
    void encryptAndDecryptRoundTrip() {
        assertThat(algorithm.encrypt(100, null)).isEqualTo(4522);
        assertThat(algorithm.decrypt(4522, null)).isEqualTo(100);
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
