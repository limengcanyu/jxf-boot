package org.asura.skywalking.support;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** 分页下标。每条对应一个实测踩过的边界 */
class PageSupportTest {

    private static final List<Integer> DATA = IntStream.rangeClosed(1, 25).boxed().toList();

    @Test
    @DisplayName("第一页取满")
    void firstPage() {
        assertThat(PageSupport.slice(DATA, 1, 10)).containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10);
    }

    @Test
    @DisplayName("末页不满时只取剩余")
    void lastPartialPage() {
        assertThat(PageSupport.slice(DATA, 3, 10)).containsExactly(21, 22, 23, 24, 25);
    }

    @Test
    @DisplayName("页码超出范围返回空列表（原来 subList 抛异常变 500）")
    void pageBeyondEnd() {
        assertThat(PageSupport.slice(DATA, 999, 10)).isEmpty();
    }

    @Test
    @DisplayName("页码为 0 或负数按第一页处理（原来 subList 负数下标直接 500）")
    void pageLessThanOne() {
        assertThat(PageSupport.slice(DATA, 0, 10)).hasSize(10);
        assertThat(PageSupport.slice(DATA, -5, 10)).hasSize(10);
    }

    @Test
    @DisplayName("页码极大不会整型溢出")
    void hugePageDoesNotOverflow() {
        assertThat(PageSupport.slice(DATA, Integer.MAX_VALUE, 10)).isEmpty();
    }

    @Test
    @DisplayName("size 非正返回空列表，而不是抛异常")
    void nonPositiveSize() {
        assertThat(PageSupport.slice(DATA, 1, 0)).isEmpty();
        assertThat(PageSupport.slice(DATA, 1, -3)).isEmpty();
    }

    @Test
    @DisplayName("空数据源返回空列表")
    void emptySource() {
        assertThat(PageSupport.slice(List.<Integer>of(), 1, 10)).isEmpty();
    }

    @Test
    @DisplayName("总页数向上取整")
    void pageCount() {
        assertThat(PageSupport.pageCount(25, 10)).isEqualTo(3);
        assertThat(PageSupport.pageCount(20, 10)).isEqualTo(2);
        assertThat(PageSupport.pageCount(0, 10)).isZero();
        assertThat(PageSupport.pageCount(1, 10)).isEqualTo(1);
    }

    @Test
    @DisplayName("size 为 0 时总页数是 0，不是 2147483647")
    void pageCountWithZeroSize() {
        // 原来 Math.ceil(1.0 / 0) = Infinity，(int) Infinity = Integer.MAX_VALUE
        assertThat(PageSupport.pageCount(1, 0)).isZero();
        assertThat(PageSupport.pageCount(100, -1)).isZero();
    }
}
