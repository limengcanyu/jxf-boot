package org.asura.mybatisplus.sharding.jdbc.domain;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PageResultTest {

    @Test
    void computesPageCountByCeiling() {
        assertThat(new PageResult<>(List.of(), 5, 1, 2).pages()).isEqualTo(3);
        assertThat(new PageResult<>(List.of(), 4, 1, 2).pages()).isEqualTo(2);
        assertThat(new PageResult<>(List.of(), 0, 1, 10).pages()).isZero();
    }

    @Test
    void copiesRecordsSoCallerCannotMutateThePage() {
        List<String> records = new java.util.ArrayList<>(List.of("a"));

        PageResult<String> page = new PageResult<>(records, 1, 1, 10);
        records.add("b");

        assertThat(page.records()).containsExactly("a");
    }

    @Test
    void rejectsInvalidArguments() {
        assertThatThrownBy(() -> new PageResult<>(List.of(), -1, 1, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("total");
        assertThatThrownBy(() -> new PageResult<>(List.of(), 0, 0, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("current");
    }
}
