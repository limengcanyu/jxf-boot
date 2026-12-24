package org.asura.graphql.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.asura.graphql.domain.Author;
import org.asura.graphql.domain.Book;
import org.asura.graphql.domain.BookPage;
import org.asura.graphql.repository.InMemoryAuthorRepository;
import org.asura.graphql.repository.InMemoryBookRepository;
import org.asura.graphql.service.dto.AddBookCommand;
import org.asura.graphql.exception.AuthorNotFoundException;
import org.asura.graphql.exception.BookNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LibraryServiceTest {

    private InMemoryAuthorRepository authorRepository;
    private InMemoryBookRepository bookRepository;
    private LibraryService service;

    @BeforeEach
    void setUp() {
        authorRepository = new InMemoryAuthorRepository();
        bookRepository = new InMemoryBookRepository();
        service = new LibraryService(authorRepository, bookRepository);

        authorRepository.save(new Author("a1", "甲", "中国"));
        authorRepository.save(new Author("a2", "乙", "日本"));
        bookRepository.save(new Book("b1", "一", "a1", 2000, 1000));
        bookRepository.save(new Book("b2", "二", "a1", 2001, 1100));
        bookRepository.save(new Book("b3", "三", "a2", 2002, 1200));
    }

    @Test
    @DisplayName("page/size 为 null 时取默认值 1 和 3")
    void appliesPagingDefaults() {
        BookPage page = service.books(null, null);

        assertThat(page.page()).isEqualTo(1);
        assertThat(page.size()).isEqualTo(3);
        assertThat(page.total()).isEqualTo(3);
    }

    @Test
    @DisplayName("size 的两个合法边界 1 与 20 都要放行，别把边界值当成越界")
    void acceptsBothSizeBoundaries() {
        assertThat(service.books(1, 1).size()).isEqualTo(1);
        assertThat(service.books(1, LibraryService.MAX_PAGE_SIZE).size())
                .isEqualTo(LibraryService.MAX_PAGE_SIZE);
    }

    @Test
    @DisplayName("size 上限是 20：不设上限等于给客户端一个打爆内存的入口")
    void rejectsOversizedPage() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.books(1, LibraryService.MAX_PAGE_SIZE + 1))
                .withMessageContaining("size 必须在 1..20 之间");
    }

    @Test
    @DisplayName("page 与 size 的下界也要拦，不能只拦上限")
    void rejectsNonPositivePaging() {
        assertThatIllegalArgumentException().isThrownBy(() -> service.books(0, 3)).withMessageContaining("page 必须 >= 1");
        assertThatIllegalArgumentException().isThrownBy(() -> service.books(1, 0)).withMessageContaining("size 必须在 1..20 之间");
    }

    @Test
    @DisplayName("页号取到 int 上限也只是空页，不能因乘法溢出变成 500")
    void hugePageReturnsEmptyPage() {
        BookPage page = service.books(Integer.MAX_VALUE, LibraryService.MAX_PAGE_SIZE);

        assertThat(page.items()).isEmpty();
        assertThat(page.total()).isEqualTo(3);
    }

    @Test
    @DisplayName("查不到的书抛 BOOK_NOT_FOUND 而不是返回 null")
    void throwsWhenBookMissing() {
        assertThatThrownBy(() -> service.book("nope"))
                .isInstanceOf(BookNotFoundException.class)
                .hasMessageContaining("nope");
    }

    @Test
    @DisplayName("新增时作者不存在要明确指出是作者的问题")
    void rejectsUnknownAuthorOnAdd() {
        assertThatThrownBy(() -> service.addBook(new AddBookCommand("新书", "nobody", 2020, 100)))
                .isInstanceOf(AuthorNotFoundException.class)
                .hasMessageContaining("nobody");
    }

    @Test
    @DisplayName("字段非法由 Book 的构造器拦住，service 不重复校验")
    void rejectsInvalidBookFields() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.addBook(new AddBookCommand("", "a1", 2020, 100)))
                .withMessageContaining("书名不能为空");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.addBook(new AddBookCommand("书", "a1", 999, 100)))
                .withMessageContaining("year 必须在 1000..2100 之间");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.addBook(new AddBookCommand("书", "a1", 2020, 0)))
                .withMessageContaining("priceCents 必须大于 0");
    }

    @Test
    @DisplayName("新增成功后能被查回，total 增加")
    void persistsNewBook() {
        Book created = service.addBook(new AddBookCommand("新书", "a2", 2020, 1500));

        assertThat(service.book(created.id()).title()).isEqualTo("新书");
        assertThat(service.books(1, 20).total()).isEqualTo(4);
    }

    @Test
    @DisplayName("booksByAuthorIds 按作者分组，没书的作者不出现在 map 里")
    void groupsBooksByAuthor() {
        Map<String, List<Book>> grouped = service.booksByAuthorIds(List.of("a1", "a2"));

        assertThat(grouped.get("a1")).extracting(Book::id).containsExactly("b1", "b2");
        assertThat(grouped.get("a2")).extracting(Book::id).containsExactly("b3");
        assertThat(bookRepository.batchCalls()).isEqualTo(1);
    }

    @Test
    @DisplayName("authorsByIds 只查一次，重复的 authorId 不会放大查询")
    void deduplicatesAuthorIds() {
        Map<String, Author> byId = service.authorsByIds(List.of("a1", "a1", "a2"));

        assertThat(byId).containsOnlyKeys("a1", "a2");
        assertThat(authorRepository.batchCalls()).isEqualTo(1);
    }

    @Test
    @DisplayName("stats 把批量与单条分开报告")
    void reportsStatsSeparately() {
        service.book("b1");
        service.booksByAuthorIds(List.of("a1"));

        var stats = service.stats();
        assertThat(stats.totalBooks()).isEqualTo(3);
        assertThat(stats.bookSingleCalls()).isEqualTo(1);
        assertThat(stats.bookBatchCalls()).isEqualTo(1);
    }

    @Test
    @DisplayName("查作者：存在时返回，不存在时抛 AUTHOR_NOT_FOUND（不是返回 null）")
    void loadsAuthorOrThrows() {
        assertThat(service.author("a2").name()).isEqualTo("乙");

        assertThatThrownBy(() -> service.author("nope"))
                .isInstanceOf(AuthorNotFoundException.class)
                .hasMessageContaining("nope");
    }

    @Test
    @DisplayName("authors 原样返回全部作者，顺序按插入")
    void listsAllAuthors() {
        assertThat(service.authors()).extracting(Author::id).containsExactly("a1", "a2");
    }
}
