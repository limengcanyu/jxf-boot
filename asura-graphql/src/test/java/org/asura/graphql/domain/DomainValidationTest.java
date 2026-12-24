package org.asura.graphql.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 领域对象自带校验与不可变约束。
 *
 * <p>这些校验放在 record 的紧凑构造器里，等于"任何路径造出来的对象都是合法的"——
 * 仓储、种子数据、新增图书都省掉一次重复校验。代价是这些分支平时不会被业务代码走到，
 * 必须由单元测试直接喂非法值。
 */
class DomainValidationTest {

    @Test
    @DisplayName("Author：id 与姓名都不能为空白，国家允许空")
    void rejectsBlankAuthorFields() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Author(" ", "甲", "中国"))
                .withMessageContaining("作者 id 不能为空");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Author("a1", null, "中国"))
                .withMessageContaining("作者姓名不能为空");

        assertThat(new Author("a1", "甲", null).country()).isNull();
    }

    @Test
    @DisplayName("Book：id 与 authorId 不能为空白")
    void rejectsBlankBookFields() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Book("", "书名", "a1", 2000, 100))
                .withMessageContaining("书籍 id 不能为空");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Book("b1", "书名", "  ", 2000, 100))
                .withMessageContaining("authorId 不能为空");
    }

    @Test
    @DisplayName("null 与空白都要拦：只测空白会让短路表达式的另一侧永远不执行")
    void rejectsNullFields() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Author(null, "甲", "中国"))
                .withMessageContaining("作者 id 不能为空");
        // name 是 "null || isBlank()"：上一条只走了 null 侧，空白侧单独补
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Author("a1", " ", "中国"))
                .withMessageContaining("作者姓名不能为空");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Book(null, "书名", "a1", 2000, 100))
                .withMessageContaining("书籍 id 不能为空");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Book("b1", null, "a1", 2000, 100))
                .withMessageContaining("书名不能为空");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Book("b1", "书名", null, 2000, 100))
                .withMessageContaining("authorId 不能为空");
    }

    @Test
    @DisplayName("year 与 priceCents 的上界/下界都要拦，越界数据落到库里就再也洗不干净")
    void rejectsOutOfRangeNumbers() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Book("b1", "书名", "a1", 2101, 100))
                .withMessageContaining("year 必须在 1000..2100 之间");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Book("b1", "书名", "a1", 2000, 0))
                .withMessageContaining("priceCents 必须大于 0");
    }

    @Test
    @DisplayName("year 的两个合法边界 1000 与 2100 都要放行，别把边界值当成越界")
    void acceptsYearBoundaries() {
        assertThat(new Book("b1", "书", "a1", 1000, 100).year()).isEqualTo(1000);
        assertThat(new Book("b2", "书", "a1", 2100, 100).year()).isEqualTo(2100);
    }

    @Test
    @DisplayName("Book 是 record，按值相等：@BatchMapping 靠它把结果分发回父对象")
    void bookEqualsByValue() {
        assertThat(new Book("b1", "书", "a1", 2000, 100))
                .isEqualTo(new Book("b1", "书", "a1", 2000, 100))
                .hasSameHashCodeAs(new Book("b1", "书", "a1", 2000, 100));
    }

    @Test
    @DisplayName("BookPage 防御性复制 items：外部 List 改了不能影响已建好的分页对象")
    void bookPageCopiesItems() {
        List<Book> items = new ArrayList<>();
        items.add(new Book("b1", "书", "a1", 2000, 100));
        BookPage page = new BookPage(items, 1, 1, 3);

        items.clear();

        assertThat(page.items()).hasSize(1);
        assertThat(page.total()).isEqualTo(1);
        assertThat(page.page()).isEqualTo(1);
        assertThat(page.size()).isEqualTo(3);
    }

    @Test
    @DisplayName("BookPage.items 不可变：拿到的列表不能反手破坏分页结果")
    void bookPageItemsAreImmutable() {
        BookPage page = new BookPage(List.of(new Book("b1", "书", "a1", 2000, 100)), 1, 1, 1);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> page.items().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }
}