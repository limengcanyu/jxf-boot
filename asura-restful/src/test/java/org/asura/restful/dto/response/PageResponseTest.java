package org.asura.restful.dto.response;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 分页响应的页数计算。
 *
 * <p>{@code of()} 是分页口径的唯一出口：{@code size<=0} 时必须回 0 页而不是除零，
 * 余数也要向上取整，否则最后一页的数据永远报不出来。
 */
class PageResponseTest {

    @Test
    @DisplayName("总页数向上取整")
    void roundsUpPages() {
        assertThat(PageResponse.of(List.of("a"), 1, 10, 21L).pages()).isEqualTo(3);
        assertThat(PageResponse.of(List.of("a"), 1, 10, 20L).pages()).isEqualTo(2);
        assertThat(PageResponse.of(List.of(), 1, 10, 0L).pages()).isZero();
    }

    @Test
    @DisplayName("size 为 0 或负数时页数是 0，不做除法")
    void zeroSizeMeansZeroPages() {
        assertThat(PageResponse.of(List.of("a"), 1, 0, 100L).pages()).isZero();
        assertThat(PageResponse.of(List.of("a"), 1, -5, 100L).pages()).isZero();
    }

    @Test
    @DisplayName("data/page/size/total 原样透传，不做二次加工")
    void passesThroughFields() {
        PageResponse<String> page = PageResponse.of(List.of("a", "b"), 2, 2, 5L);

        assertThat(page.data()).containsExactly("a", "b");
        assertThat(page.page()).isEqualTo(2);
        assertThat(page.size()).isEqualTo(2);
        assertThat(page.total()).isEqualTo(5L);
    }
}