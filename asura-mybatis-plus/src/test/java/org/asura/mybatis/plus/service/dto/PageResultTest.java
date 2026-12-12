package org.asura.mybatis.plus.service.dto;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PageResultTest {

    @Test
    void pagesUsesCeilingDivision() {
        assertThat(new PageResult<>(List.of(), 1, 10, 21).pages()).isEqualTo(3);
        assertThat(new PageResult<>(List.of(), 1, 10, 20).pages()).isEqualTo(2);
        assertThat(new PageResult<>(List.of(), 1, 10, 0).pages()).isZero();
    }

    @Test
    void mapKeepsPagingMetadata() {
        PageResult<Integer> source = new PageResult<>(List.of(1, 2), 2, 2, 6);

        PageResult<String> mapped = source.map(String::valueOf);

        assertThat(mapped.items()).containsExactly("1", "2");
        assertThat(mapped.page()).isEqualTo(2);
        assertThat(mapped.size()).isEqualTo(2);
        assertThat(mapped.total()).isEqualTo(6);
    }
}
