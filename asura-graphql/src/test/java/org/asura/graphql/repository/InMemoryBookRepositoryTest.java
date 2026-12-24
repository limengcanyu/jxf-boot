package org.asura.graphql.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.asura.graphql.domain.Book;
import org.asura.graphql.domain.BookPage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class InMemoryBookRepositoryTest {

    private InMemoryBookRepository repository;

    @BeforeEach
    void setUp() {
        repository = new InMemoryBookRepository();
        repository.save(new Book("b1", "一", "a1", 2000, 1000));
        repository.save(new Book("b2", "二", "a1", 2001, 1100));
        repository.save(new Book("b3", "三", "a2", 2002, 1200));
    }

    @Test
    @DisplayName("分页保持插入顺序，total 是总数而不是本页条数")
    void paginatesInInsertionOrder() {
        BookPage firstPage = repository.findPage(1, 2);

        assertThat(firstPage.items()).extracting(Book::id).containsExactly("b1", "b2");
        assertThat(firstPage.total()).isEqualTo(3);
        assertThat(firstPage.page()).isEqualTo(1);
        assertThat(firstPage.size()).isEqualTo(2);
    }

    @Test
    @DisplayName("页码越界返回空 items，但 total 仍然正确")
    void returnsEmptyItemsBeyondLastPage() {
        BookPage page = repository.findPage(5, 2);

        assertThat(page.items()).isEmpty();
        assertThat(page.total()).isEqualTo(3);
    }

    @Test
    @DisplayName("最后一页可能不满，不能越界取到别人的数据")
    void lastPageIsTruncated() {
        BookPage page = repository.findPage(2, 2);

        assertThat(page.items()).extracting(Book::id).containsExactly("b3");
    }

    @Test
    @DisplayName("批量查作者的书只计一次，与作者数量无关")
    void countsBatchLookupOnce() {
        List<Book> books = repository.findByAuthorIdIn(List.of("a1", "a2"));

        assertThat(books).hasSize(3);
        assertThat(repository.batchCalls()).isEqualTo(1);
    }

    @Test
    @DisplayName("批量按作者取书要真的过滤：不属于这些作者的书不能混进来")
    void batchLookupFiltersByAuthor() {
        repository.save(new Book("b-other", "别的作者的书", "a9", 2000, 100));

        List<Book> books = repository.findByAuthorIdIn(List.of("a1"));

        assertThat(books).isNotEmpty();
        assertThat(books).allSatisfy(book -> assertThat(book.authorId()).isEqualTo("a1"));
        assertThat(books).extracting(Book::id).doesNotContain("b-other");
    }

    @Test
    @DisplayName("save 返回刚存进去的那本书，返回 null 会让上层拿到空对象")
    void saveReturnsStoredBook() {
        Book book = new Book("b-new", "新书", "a1", 2020, 100);

        assertThat(repository.save(book)).isSameAs(book);
        assertThat(repository.findById("b-new")).contains(book);
    }

    @Test
    @DisplayName("页码大到乘法溢出时返回空页，不能把 IndexOutOfBoundsException 漏给调用方")
    void hugePageNumberDoesNotOverflow() {
        BookPage page = repository.findPage(Integer.MAX_VALUE, 20);

        assertThat(page.items()).isEmpty();
        assertThat(page.total()).isEqualTo(3);
        assertThat(page.page()).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    @DisplayName("空作者集合不算一次批量调用")
    void doesNotCountEmptyBatch() {
        assertThat(repository.findByAuthorIdIn(List.of())).isEmpty();
        assertThat(repository.findByAuthorIdIn(null)).isEmpty();

        assertThat(repository.batchCalls()).isZero();
    }

    @Test
    @DisplayName("单条查询与批量查询分开计数")
    void separatesSingleAndBatchCounters() {
        repository.findById("b1");
        repository.findById("nope");
        repository.findByAuthorIdIn(List.of("a1"));

        assertThat(repository.singleCalls()).isEqualTo(2);
        assertThat(repository.batchCalls()).isEqualTo(1);
    }

    @Test
    @DisplayName("nextId 不重复，新增的书能按 id 查回")
    void generatesUniqueIds() {
        String first = repository.nextId();
        String second = repository.nextId();

        assertThat(first).isNotEqualTo(second);
        repository.save(new Book(first, "新书", "a1", 2024, 999));
        assertThat(repository.findById(first)).isPresent();
    }

    @Test
    @DisplayName("findAll 按插入顺序返回全部，count 与之一致")
    void findAllKeepsInsertionOrder() {
        assertThat(repository.findAll()).extracting(Book::id).containsExactly("b1", "b2", "b3");
        assertThat(repository.count()).isEqualTo(3);
    }
}
