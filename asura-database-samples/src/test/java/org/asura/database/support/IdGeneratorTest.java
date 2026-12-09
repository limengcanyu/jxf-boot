package org.asura.database.support;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 主键生成器：从 1000 之后起、单调递增，保证与 db/data.sql 的种子 id（1~3）不撞。
 */
class IdGeneratorTest {

    @Test
    void generatesIncreasingIdsAboveSeedRange() {
        IdGenerator generator = new IdGenerator();

        long first = generator.next();
        long second = generator.next();

        assertThat(first).isGreaterThan(1000);
        assertThat(second).isEqualTo(first + 1);
    }
}
