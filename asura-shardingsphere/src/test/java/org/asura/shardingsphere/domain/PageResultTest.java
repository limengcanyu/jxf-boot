package org.asura.shardingsphere.domain;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 分页结果：页码从 1 开始，总页数按上取整。
 */
class PageResultTest {

    @Test
    void computesPagesByCeiling() {
        assertThat(new PageResult<>(List.of(), 21, 1, 10).pages()).isEqualTo(3);
        assertThat(new PageResult<>(List.of(), 20, 2, 10).pages()).isEqualTo(2);
        assertThat(new PageResult<>(List.of(), 0, 1, 10).pages()).isZero();
    }

    @Test
    void rejectsIllegalPagingArguments() {
        assertThatThrownBy(() -> new PageResult<>(List.of(), 0, 0, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("页码");
        assertThatThrownBy(() -> new PageResult<>(List.of(), 0, 1, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("每页条数");
    }

    /** 页码与每页条数的下界是 1（闭区间），size=1 必须能构造出来。 */
    @Test
    void acceptsTheLowerBoundOfBothAxes() {
        PageResult<String> single = new PageResult<>(List.of(), 1, 1, 1);

        assertThat(single.current()).isEqualTo(1);
        assertThat(single.size()).isEqualTo(1);
        assertThat(single.pages()).isEqualTo(1);
    }

    @Test
    void keepsRecordsAsIs() {
        List<String> records = List.of("a", "b");

        assertThat(new PageResult<>(records, 2, 1, 10).records()).containsExactly("a", "b");
    }
}
