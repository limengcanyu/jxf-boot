package org.asura.flowable.web.dto;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 分页换算的纯单元测试：页码从 1 开始，offset 与 first/last 别算错。
 */
class PageResultTest {

    @Test
    @DisplayName("第一页：first=true，last=false")
    void firstPage() {
        PageResult<String> page = PageResult.of(List.of("a", "b"), 25, 1, 10);

        assertThat(page.totalPages()).isEqualTo(3);
        assertThat(page.first()).isTrue();
        assertThat(page.last()).isFalse();
    }

    @Test
    @DisplayName("最后一页：last=true")
    void lastPage() {
        PageResult<String> page = PageResult.of(List.of("y"), 21, 3, 10);

        assertThat(page.first()).isFalse();
        assertThat(page.last()).isTrue();
    }

    @Test
    @DisplayName("空结果：totalPages=0，同时是首页也是末页")
    void emptyPage() {
        PageResult<String> page = PageResult.of(List.of(), 0, 1, 10);

        assertThat(page.totalPages()).isZero();
        assertThat(page.first()).isTrue();
        assertThat(page.last()).isTrue();
    }

    @Test
    @DisplayName("页码换算成 Flowable 的偏移量")
    void offset() {
        assertThat(PageResult.offset(1, 10)).isZero();
        assertThat(PageResult.offset(3, 20)).isEqualTo(40);
    }

    @Test
    @DisplayName("超大页码不溢出成负数，夹到 int 上限")
    void offsetDoesNotOverflow() {
        assertThat(PageResult.offset(Integer.MAX_VALUE, 100)).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    @DisplayName("分页参数越界直接拒绝")
    void rejectInvalidPage() {
        assertThatThrownBy(() -> PageResult.requireValid(0, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("page");
        assertThatThrownBy(() -> PageResult.requireValid(1, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("size");
        assertThatThrownBy(() -> PageResult.requireValid(1, 101))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("size");
    }

    @Test
    @DisplayName("边界都是闭区间：page=1、size=1、size=100 全部放行")
    void acceptsInclusiveBounds() {
        PageResult.requireValid(1, 1);
        PageResult.requireValid(1, 100);

        // 不抛即通过；再确认越界那侧仍然拒，避免"整段校验被删掉"也能绿
        assertThatThrownBy(() -> PageResult.requireValid(0, 100))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PageResult.requireValid(1, 101))
                .isInstanceOf(IllegalArgumentException.class);
    }
}