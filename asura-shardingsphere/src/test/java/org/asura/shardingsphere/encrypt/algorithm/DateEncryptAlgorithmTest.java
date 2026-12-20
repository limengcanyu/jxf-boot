package org.asura.shardingsphere.encrypt.algorithm;

import java.sql.Date;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class DateEncryptAlgorithmTest {

    private final DateEncryptAlgorithm algorithm = new DateEncryptAlgorithm();

    @Test
    void encryptShiftsLocalDateByFixedDayOffset() {
        Object cipher = algorithm.encrypt(LocalDate.of(2024, 1, 1), null);

        assertThat(cipher).isEqualTo(Date.valueOf(LocalDate.of(1994, 6, 22)));
    }

    @Test
    void encryptAcceptsSqlDateAndDecryptRestoresLocalDate() {
        Object cipher = algorithm.encrypt(Date.valueOf(LocalDate.of(2024, 1, 1)), null);

        assertThat(algorithm.decrypt(cipher, null)).isEqualTo(LocalDate.of(2024, 1, 1));
    }

    /**
     * 月末与闰日：用年月日做平移时，31 日减 5 个月会被截断成 30 日，往返后差一天。
     * 这几条是那个缺陷的最小复现集。
     */
    @ParameterizedTest
    @ValueSource(strings = {"2020-01-29", "2020-01-31", "2020-02-29", "2024-03-31", "2023-05-31", "2024-08-31"})
    void monthEndAndLeapDayRoundTrip(String plain) {
        LocalDate value = LocalDate.parse(plain);

        Object cipher = algorithm.encrypt(value, null);

        assertThat(algorithm.decrypt(cipher, null)).isEqualTo(value);
    }

    @Test
    void everyDayOfALeapYearRoundTrips() {
        LocalDate start = LocalDate.of(2024, 1, 1);
        for (int i = 0; i < 366; i++) {
            LocalDate value = start.plusDays(i);
            assertThat(algorithm.decrypt(algorithm.encrypt(value, null), null))
                    .as("日期 %s 往返后变了", value)
                    .isEqualTo(value);
        }
    }

    @Test
    void decryptAcceptsLocalDateAsDriversMayReturnIt() {
        assertThat(algorithm.decrypt(LocalDate.of(1994, 6, 22), null)).isEqualTo(LocalDate.of(2024, 1, 1));
    }

    @Test
    void unsupportedTypesYieldNull() {
        assertThat(algorithm.encrypt("2024-01-01", null)).isNull();
        assertThat(algorithm.decrypt(LocalDate.of(2024, 1, 1).toString(), null)).isNull();
    }

    @Test
    void metadataMarksNoAssistedOrRangeQuery() {
        assertThat(algorithm.getType()).isEqualTo("DATE");
        assertThat(algorithm.getMetaData().isSupportDecrypt()).isTrue();
        assertThat(algorithm.getMetaData().isSupportEquivalentFilter()).isFalse();
        assertThat(algorithm.getMetaData().isSupportLike()).isFalse();
        assertThat(algorithm.toConfiguration().getType()).isEqualTo("DATE");
    }
}