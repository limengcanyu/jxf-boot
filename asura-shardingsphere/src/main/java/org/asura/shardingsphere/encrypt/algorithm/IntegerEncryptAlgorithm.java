package org.asura.shardingsphere.encrypt.algorithm;

import org.apache.shardingsphere.encrypt.spi.EncryptAlgorithm;
import org.apache.shardingsphere.encrypt.spi.EncryptAlgorithmMetaData;
import org.apache.shardingsphere.infra.algorithm.core.config.AlgorithmConfiguration;
import org.apache.shardingsphere.infra.algorithm.core.context.AlgorithmSQLContext;

import java.util.Properties;

/**
 * 整数加密算法：密文 = 明文 * 25 + 2022。
 *
 * <p>全程用 {@code long}：拿 {@code int} 算时，明文超过 85,849,183 就会在 {@code * 25} 时溢出成负数
 * （1 亿 → -1,794,965,274），密文落库看着"有值"，读出来却是另一条业务数据；用户 ID、手机号尾号这类
 * 字段都在这个量级上。解密侧也不再"见数就除"：密文不满足 {@code (密文 - 2022) % 25 == 0} 时说明
 * 落库的不是本算法产出的值（被别的程序写过、被截断过），此时静默返回一个错数是更坏的选择，直接抛错。
 */
public final class IntegerEncryptAlgorithm implements EncryptAlgorithm {

    /** 线性偏移量。 */
    private static final long OFFSET = 2022L;

    /** 乘数，同时充当密文的校验模数。 */
    private static final long MULTIPLIER = 25L;

    private static final EncryptAlgorithmMetaData META_DATA = new EncryptAlgorithmMetaData(true, true, false);

    @Override
    public Object encrypt(Object plainValue, AlgorithmSQLContext algorithmSQLContext) {
        if (plainValue instanceof Number number) {
            return Math.addExact(Math.multiplyExact(number.longValue(), MULTIPLIER), OFFSET);
        }
        return null;
    }

    @Override
    public Object decrypt(Object cipherValue, AlgorithmSQLContext algorithmSQLContext) {
        if (cipherValue instanceof Number number) {
            long shifted = Math.subtractExact(number.longValue(), OFFSET);
            if (shifted % MULTIPLIER != 0) {
                throw new IllegalArgumentException(
                        "密文 " + number + " 不是本算法产出的值（应满足 (密文 - " + OFFSET + ") % " + MULTIPLIER + " == 0）");
            }
            return shifted / MULTIPLIER;
        }
        return null;
    }

    @Override
    public EncryptAlgorithmMetaData getMetaData() {
        return META_DATA;
    }

    @Override
    public AlgorithmConfiguration toConfiguration() {
        return new AlgorithmConfiguration(getType(), new Properties());
    }

    @Override
    public String getType() {
        return "INTEGER";
    }
}