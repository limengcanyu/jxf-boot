package org.asura.shardingsphere.web.dto;

import java.util.List;

import org.asura.shardingsphere.domain.PageResult;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PageResponseTest {

    @Test
    void mirrorsPageResultFields() {
        PageResponse<String> response = PageResponse.from(new PageResult<>(List.of("a"), 21, 2, 10));

        assertThat(response.records()).containsExactly("a");
        assertThat(response.total()).isEqualTo(21);
        assertThat(response.current()).isEqualTo(2);
        assertThat(response.size()).isEqualTo(10);
        assertThat(response.pages()).isEqualTo(3);
    }
}
