package org.asura.graphql.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.asura.graphql.domain.Author;
import org.asura.graphql.domain.Book;
import org.asura.graphql.service.LibraryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@code Author.books} 的批量解析器。
 *
 * <p>这里的断言重点不是"数据对不对"，而是**调用次数**：{@code authors { books { title } }}
 * 一次请求里 3 个作者只能换 1 次仓储查询。写成普通 {@code @SchemaMapping} 时结果完全一样，
 * 只有计数能区分。
 */
class AuthorBooksResolverTest {

    private LibraryService service;
    private AuthorBooksResolver resolver;

    private final Author calvino = new Author("a1", "卡尔维诺", "意大利");
    private final Author borges = new Author("a2", "博尔赫斯", "阿根廷");
    private final Author zhang = new Author("a3", "张爱玲", "中国");

    @BeforeEach
    void setUp() {
        service = mock(LibraryService.class);
        resolver = new AuthorBooksResolver(service);
    }

    @Test
    @DisplayName("三个作者只查一次库，而不是每人一次")
    void queriesOnceForAllAuthors() {
        when(service.booksByAuthorIds(List.of("a1", "a2", "a3"))).thenReturn(Map.of(
                "a1", List.of(new Book("b1", "看不见的城市", "a1", 1972, 4500)),
                "a2", List.of(new Book("b4", "小径分岔的花园", "a2", 1941, 3200)),
                "a3", List.of(new Book("b6", "倾城之恋", "a3", 1943, 2800))));

        Map<Author, List<Book>> resolved = resolver.books(List.of(calvino, borges, zhang));

        assertThat(resolved).hasSize(3);
        assertThat(resolved.get(calvino)).extracting(Book::id).containsExactly("b1");
        assertThat(resolved.get(borges)).extracting(Book::id).containsExactly("b4");
        assertThat(resolved.get(zhang)).extracting(Book::id).containsExactly("b6");

        verify(service).booksByAuthorIds(List.of("a1", "a2", "a3"));
        verifyNoMoreInteractions(service);
    }

    @Test
    @DisplayName("没有书的作者必须映射成空列表：schema 是 [Book!]!，null 会让整个 data 变 null")
    void mapsMissingAuthorToEmptyList() {
        when(service.booksByAuthorIds(List.of("a1", "a9"))).thenReturn(Map.of(
                "a1", List.of(new Book("b1", "看不见的城市", "a1", 1972, 4500))));

        Map<Author, List<Book>> resolved = resolver.books(List.of(calvino, new Author("a9", "新人", "中国")));

        assertThat(resolved.get(new Author("a9", "新人", "中国"))).isNotNull().isEmpty();
    }

    @Test
    @DisplayName("结果按入参顺序返回：LinkedHashMap 保证分发顺序稳定，用 HashMap 会随 key 的 hash 抖动")
    void keepsInputOrder() {
        when(service.booksByAuthorIds(List.of("a3", "a1"))).thenReturn(Map.of());

        Map<Author, List<Book>> resolved = resolver.books(List.of(zhang, calvino));

        assertThat(new ArrayList<>(resolved.keySet())).containsExactly(zhang, calvino);
    }

    @Test
    @DisplayName("作者的书不串门：分组按 authorId 取，不是按位置对齐")
    void doesNotCrossWireBooks() {
        Book extra = new Book("b7", "金锁记", "a3", 1943, 2600);
        when(service.booksByAuthorIds(List.of("a3"))).thenReturn(Map.of("a3", List.of(extra)));

        Map<Author, List<Book>> resolved = resolver.books(List.of(zhang));

        assertThat(resolved.get(zhang)).containsExactly(extra);
    }

    @Test
    @DisplayName("空入参不查库，直接返回空 map")
    void returnsEmptyForNoAuthors() {
        when(service.booksByAuthorIds(List.of())).thenReturn(Map.of());

        assertThat(resolver.books(List.of())).isEmpty();
    }
}