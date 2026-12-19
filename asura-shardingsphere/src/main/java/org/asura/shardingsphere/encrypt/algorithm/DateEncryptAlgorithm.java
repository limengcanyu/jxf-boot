package org.asura.shardingsphere.encrypt.algorithm;

import org.apache.shardingsphere.encrypt.spi.EncryptAlgorithm;
import org.apache.shardingsphere.encrypt.spi.EncryptAlgorithmMetaData;
import org.apache.shardingsphere.infra.algorithm.core.config.AlgorithmConfiguration;
import org.apache.shardingsphere.infra.algorithm.core.context.AlgorithmSQLContext;

import java.sql.Date;
import java.time.LocalDate;
import java.util.Properties;

/**
 * 日期加密算法：明文日期整体平移 30 年 5 个月 21 天。
 */
public final class DateEncryptAlgorithm implements EncryptAlgorithm {

    private static final EncryptAlgorithmMetaData META_DATA = new EncryptAlgorithmMetaData(true, false, false);

    @Override
    public Object encrypt(Object plainValue, AlgorithmSQLContext algorithmSQLContext) {
        if (plainValue instanceof LocalDate value) {
            return Date.valueOf(value.minusYears(30).plusMonths(5).plusDays(21));
        }
        if (plainValue instanceof Date value) {
            return Date.valueOf(value.toLocalDate().minusYears(30).plusMonths(5).plusDays(21));
        }
        return null;
    }

    @Override
    public Object decrypt(Object cipherValue, AlgorithmSQLContext algorithmSQLContext) {
        if (cipherValue instanceof Date value) {
            return value.toLocalDate().plusYears(30).minusMonths(5).minusDays(21);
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
        return "DATE";
    }
}
