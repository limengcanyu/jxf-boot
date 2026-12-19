package org.asura.shardingsphere.encrypt.algorithm;

import java.sql.Date;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DateEncryptAlgorithmTest {

    private final DateEncryptAlgorithm algorithm = new DateEncryptAlgorithm();

    @Test
    void encryptShiftsLocalDateByThirtyYearsFiveMonthsTwentyOneDays() {
        Object cipher = algorithm.encrypt(LocalDate.of(2024, 1, 1), null);

        assertThat(cipher).isEqualTo(Date.valueOf(LocalDate.of(1994, 6, 22)));
    }

    @Test
    void encryptAcceptsSqlDateAndDecryptRestoresLocalDate() {
        Object cipher = algorithm.encrypt(Date.valueOf(LocalDate.of(2024, 1, 1)), null);

        assertThat(algorithm.decrypt(cipher, null)).isEqualTo(LocalDate.of(2024, 1, 1));
    }

    @Test
    void unsupportedTypesYieldNull() {
        assertThat(algorithm.encrypt("2024-01-01", null)).isNull();
        assertThat(algorithm.decrypt(LocalDate.of(2024, 1, 1), null)).isNull();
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
