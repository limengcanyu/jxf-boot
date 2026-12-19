package org.asura.graphql.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.asura.graphql.controller.dto.StatsResponse;
import org.asura.graphql.domain.Author;
import org.asura.graphql.domain.Book;
import org.asura.graphql.domain.BookPage;
import org.asura.graphql.service.LibraryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 查询入口只做转发。
 *
 * <p>这一层的价值全在"什么都不加"：不加缓存、不改参数、不吞异常。
 * 所以断言方式统一为"服务层收到什么、返回什么就原样交出去"，而不是构造真数据。
 */
class LibraryQueryControllerTest {

    private LibraryService service;
    private LibraryQueryController controller;

    @BeforeEach
    void setUp() {
        service = mock(LibraryService.class);
        controller = new LibraryQueryController(service);
    }

    @Test
    @DisplayName("book：id 原样下传，返回值原样上抛")
    void delegatesBook() {
        Book book = new Book("b1", "看不见的城市", "a1", 1972, 4500);
        when(service.book("b1")).thenReturn(book);

        assertThat(controller.book("b1")).isSameAs(book);
        verify(service).book("b1");
    }

    @Test
    @DisplayName("books：null 也原样下传，默认值由服务层决定，控制器不替它拍板")
    void delegatesPagingWithoutFillingDefaults() {
        BookPage page = new BookPage(List.of(), 0, 1, 3);
        when(service.books(null, null)).thenReturn(page);

        assertThat(controller.books(null, null)).isSameAs(page);
        verify(service).books(null, null);
    }

    @Test
    @DisplayName("books：显式分页参数不能被悄悄改写")
    void passesPagingThrough() {
        BookPage page = new BookPage(List.of(), 8, 2, 5);
        when(service.books(2, 5)).thenReturn(page);

        assertThat(controller.books(2, 5)).isSameAs(page);
    }

    @Test
    @DisplayName("author 与 authors 都只转发")
    void delegatesAuthorQueries() {
        Author author = new Author("a1", "卡尔维诺", "意大利");
        when(service.author("a1")).thenReturn(author);
        when(service.authors()).thenReturn(List.of(author));

        assertThat(controller.author("a1")).isSameAs(author);
        assertThat(controller.authors()).containsExactly(author);
    }

    @Test
    @DisplayName("stats：诊断数据原样上抛，不在这里重算")
    void delegatesStats() {
        StatsResponse stats = new StatsResponse(8, 1, 2, 3, 4);
        when(service.stats()).thenReturn(stats);

        assertThat(controller.stats()).isSameAs(stats);
    }
}