package org.asura.shardingsphere;

import org.asura.shardingsphere.encrypt.algorithm.DateEncryptAlgorithm;
import org.asura.shardingsphere.encrypt.algorithm.IntegerEncryptAlgorithm;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ShardingSphere 5.5 已移除内置的 AES/MD5 加密算法，这里改为验证项目自定义的加密算法实现。
 */
public class AESEncryptAlgorithmTests {

    @Test
    public void integerEncrypt() {
        IntegerEncryptAlgorithm algorithm = new IntegerEncryptAlgorithm();
        Object encrypted = algorithm.encrypt(1234, null);
        Object decrypted = algorithm.decrypt(encrypted, null);
        System.out.println("encrypted: " + encrypted + ", decrypted: " + decrypted);
        assertThat(decrypted).isEqualTo(1234);
    }

    @Test
    public void dateEncrypt() {
        DateEncryptAlgorithm algorithm = new DateEncryptAlgorithm();
        LocalDateTime now = LocalDateTime.now();
        Object encrypted = algorithm.encrypt(now, null);
        Object decrypted = algorithm.decrypt(encrypted, null);
        System.out.println("encrypted: " + encrypted + ", decrypted: " + decrypted);
        assertThat(decrypted).isNotNull();
    }

}
