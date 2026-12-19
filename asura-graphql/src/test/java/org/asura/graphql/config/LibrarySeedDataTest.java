package org.asura.graphql.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.asura.graphql.domain.Author;
import org.asura.graphql.domain.Book;
import org.asura.graphql.repository.InMemoryAuthorRepository;
import org.asura.graphql.repository.InMemoryBookRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationRunner;

/**
 * 种子数据。
 *
 * <p>两条必须钉住：① 幂等——同一个上下文里 runner 被跑两次（测试、devtools 重启、多次 refresh）
 * 不能把书库变成 16 本；② 8 本书都有归属，且每人本数对得上。
 * 数据本身写错（比如 b3 的 authorId 写成 a2）在 schema 层面完全合法，只有人工核对能发现。
 */
class LibrarySeedDataTest {

    private InMemoryAuthorRepository authorRepository;
    private InMemoryBookRepository bookRepository;
    private ApplicationRunner runner;

    @BeforeEach
    void setUp() {
        authorRepository = new InMemoryAuthorRepository();
        bookRepository = new InMemoryBookRepository();
        runner = new LibrarySeedData().seedLibrary(authorRepository, bookRepository);
    }

    @Test
    @DisplayName("空库时播种：3 位作者 8 本书")
    void seedsEmptyLibrary() throws Exception {
        runner.run(null);

        assertThat(authorRepository.findAll()).extracting(Author::id).containsExactly("a1", "a2", "a3");
        assertThat(bookRepository.count()).isEqualTo(8);
        assertThat(bookRepository.findAll()).extracting(Book::id)
                .containsExactly("b1", "b2", "b3", "b4", "b5", "b6", "b7", "b8");
    }

    @Test
    @DisplayName("跑第二次不重复播种：这个判断就是幂等的全部实现")
    void isIdempotent() throws Exception {
        runner.run(null);
        runner.run(null);

        assertThat(authorRepository.count()).isEqualTo(3);
        assertThat(bookRepository.count()).isEqualTo(8);
    }

    @Test
    @DisplayName("已有任意作者就整体跳过，不做部分补齐")
    void skipsWhenAnyDataExists() throws Exception {
        authorRepository.save(new Author("x1", "别人", "中国"));

        runner.run(null);

        assertThat(authorRepository.findAll()).extracting(Author::id).containsExactly("x1");
        assertThat(bookRepository.count()).isZero();
    }

    @Test
    @DisplayName("每本书的 authorId 都指向真实作者，且卡尔维诺 3 本、博尔赫斯 2 本、张爱玲 3 本")
    void everyBookBelongsToKnownAuthor() throws Exception {
        runner.run(null);

        List<Book> books = bookRepository.findAll();
        assertThat(books).allSatisfy(book ->
                assertThat(authorRepository.existsById(book.authorId()))
                        .as("书籍 %s 的 authorId %s", book.id(), book.authorId())
                        .isTrue());

        assertThat(books).filteredOn(book -> book.authorId().equals("a1")).hasSize(3);
        assertThat(books).filteredOn(book -> book.authorId().equals("a2")).hasSize(2);
        assertThat(books).filteredOn(book -> book.authorId().equals("a3")).hasSize(3);
    }

    @Test
    @DisplayName("种子书的价格与年份都过得了 Book 的校验，不需要额外补数据")
    void seedBooksAreValid() throws Exception {
        runner.run(null);

        assertThat(bookRepository.findAll()).allSatisfy(book -> {
            assertThat(book.year()).isBetween(1000, 2100);
            assertThat(book.priceCents()).isPositive();
        });
    }
}