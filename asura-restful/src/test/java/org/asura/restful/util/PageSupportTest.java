package org.asura.restful.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** 分页下标。这里每一条对应一个真实踩过的边界 */
class PageSupportTest {

    private static final List<Integer> DATA = IntStream.rangeClosed(1, 25).boxed().toList();

    @Test
    @DisplayName("第一页取满")
    void firstPage() {
        assertThat(PageSupport.slice(DATA, 1, 10)).containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10);
    }

    @Test
    @DisplayName("最后一页只取剩余元素，不越界")
    void lastPartialPage() {
        assertThat(PageSupport.slice(DATA, 3, 10)).containsExactly(21, 22, 23, 24, 25);
    }

    @Test
    @DisplayName("页码超出范围返回空列表（原来抛 IllegalArgumentException 变 500）")
    void pageBeyondEnd() {
        assertThat(PageSupport.slice(DATA, 999, 10)).isEmpty();
        assertThat(PageSupport.slice(DATA, 4, 10)).isEmpty();
    }

    @Test
    @DisplayName("页码极大时不会整型溢出成负数")
    void hugePageDoesNotOverflow() {
        // (Integer.MAX_VALUE - 1) * 10 用 int 算会溢出成负数，subList 就会抛 IndexOutOfBounds
        assertThat(PageSupport.slice(DATA, Integer.MAX_VALUE, 10)).isEmpty();
    }

    @Test
    @DisplayName("页码小于 1 按第一页处理")
    void pageLessThanOne() {
        assertThat(PageSupport.slice(DATA, 0, 10)).hasSize(10);
        assertThat(PageSupport.slice(DATA, -5, 10)).hasSize(10);
    }

    @Test
    @DisplayName("每页条数为 0 或负数时返回空列表（原来 to 被夹成负数，subList 直接抛）")
    void nonPositiveSize() {
        assertThat(PageSupport.slice(DATA, 1, 0)).isEmpty();
        assertThat(PageSupport.slice(DATA, 1, -5)).isEmpty();
        assertThat(PageSupport.slice(DATA, 3, -5)).isEmpty();
    }

    @Test
    @DisplayName("空数据源返回空列表")
    void emptySource() {
        assertThat(PageSupport.slice(List.<Integer>of(), 1, 10)).isEmpty();
    }

    @Test
    @DisplayName("不修改原列表，且结果是原列表的视图")
    void doesNotMutateSource() {
        List<Integer> sliced = PageSupport.slice(DATA, 2, 10);
        assertThat(DATA).hasSize(25);
        assertThat(sliced).containsExactly(11, 12, 13, 14, 15, 16, 17, 18, 19, 20);
    }
}