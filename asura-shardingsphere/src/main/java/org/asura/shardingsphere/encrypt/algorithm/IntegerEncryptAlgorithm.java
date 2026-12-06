package org.asura.shardingsphere.encrypt.algorithm;

import org.apache.shardingsphere.encrypt.spi.EncryptAlgorithm;
import org.apache.shardingsphere.encrypt.spi.EncryptAlgorithmMetaData;
import org.apache.shardingsphere.infra.algorithm.core.config.AlgorithmConfiguration;
import org.apache.shardingsphere.infra.algorithm.core.context.AlgorithmSQLContext;

import java.util.Properties;

/**
 * 整数加密算法：密文 = 明文 * 25 + 2022。
 */
public final class IntegerEncryptAlgorithm implements EncryptAlgorithm {

    private static final EncryptAlgorithmMetaData META_DATA = new EncryptAlgorithmMetaData(true, true, false);

    @Override
    public Object encrypt(Object plainValue, AlgorithmSQLContext algorithmSQLContext) {
        if (plainValue instanceof Number number) {
            return number.intValue() * 25 + 2022;
        }
        return null;
    }

    @Override
    public Object decrypt(Object cipherValue, AlgorithmSQLContext algorithmSQLContext) {
        if (cipherValue instanceof Number number) {
            return (number.intValue() - 2022) / 25;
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
