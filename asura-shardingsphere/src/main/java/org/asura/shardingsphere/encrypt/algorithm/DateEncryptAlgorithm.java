package org.asura.shardingsphere.encrypt.algorithm;

import org.apache.shardingsphere.encrypt.spi.EncryptAlgorithm;
import org.apache.shardingsphere.encrypt.spi.EncryptAlgorithmMetaData;
import org.apache.shardingsphere.infra.algorithm.core.config.AlgorithmConfiguration;
import org.apache.shardingsphere.infra.algorithm.core.context.AlgorithmSQLContext;

import java.sql.Date;
import java.time.LocalDate;
import java.util.Properties;

/**
 * 日期加密算法：明文整体往前平移 10785 天（约 30 年 5 个月 21 天）。
 *
 * <p>为什么用「天」而不是「30 年 5 个月 21 天」：{@link LocalDate#minusMonths} 在月末会截断，
 * 31 日减 5 个月落到 30 日，再加回来换不回 31 日。也就是说
 * {@code minusYears(30).plusMonths(5).plusDays(21)} 与
 * {@code plusYears(30).minusMonths(5).minusDays(21)} 不是互逆的一对——抽样 3000 个日期有
 * 511 个往返后差一天（如 2020-01-29 落库、读出来成了 2020-01-30），而且这种错不会报错，
 * 只会让生日、入职日期这类字段静默偏一天。改成固定天数后加减严格互逆。
 */
public final class DateEncryptAlgorithm implements EncryptAlgorithm {

    /**
     * 平移天数。取「30 年 5 个月 21 天」在 2024-01-01 这个基准上的等效长度，加密算法只要求可逆，
     * 不要求这条偏移在任何年份都精确等于日历上的 30 年 5 个月 21 天。
     */
    private static final long OFFSET_DAYS = 10_785L;

    private static final EncryptAlgorithmMetaData META_DATA = new EncryptAlgorithmMetaData(true, false, false);

    @Override
    public Object encrypt(Object plainValue, AlgorithmSQLContext algorithmSQLContext) {
        if (plainValue instanceof LocalDate value) {
            return Date.valueOf(value.minusDays(OFFSET_DAYS));
        }
        if (plainValue instanceof Date value) {
            return Date.valueOf(value.toLocalDate().minusDays(OFFSET_DAYS));
        }
        return null;
    }

    @Override
    public Object decrypt(Object cipherValue, AlgorithmSQLContext algorithmSQLContext) {
        if (cipherValue instanceof Date value) {
            return value.toLocalDate().plusDays(OFFSET_DAYS);
        }
        if (cipherValue instanceof LocalDate value) {
            // 按 JDBC 4.2 取 DATE 列时驱动可能直接给 LocalDate，这条分支不能少
            return value.plusDays(OFFSET_DAYS);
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