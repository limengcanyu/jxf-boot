package org.asura.graphql.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.asura.graphql.domain.Author;
import org.asura.graphql.domain.Book;
import org.asura.graphql.service.LibraryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@code Book.author} 的批量解析器 —— 反方向的 N+1。
 *
 * <p>除了计数，这里还有一条很少被写出来的规则：父对象指向的作者不存在时**主动抛**，
 * 而不是返回 null。schema 是 {@code author: Author!}，返回 null 会让整个 {@code data} 变成 null，
 * 客户端只看到一句"cannot return null for non-nullable field"；抛异常至少能带上哪本书坏了。
 */
class BookAuthorResolverTest {

    private LibraryService service;
    private BookAuthorResolver resolver;

    private final Author calvino = new Author("a1", "卡尔维诺", "意大利");
    private final Book city = new Book("b1", "看不见的城市", "a1", 1972, 4500);
    private final Book winter = new Book("b2", "如果在冬夜，一个旅人", "a1", 1979, 5200);

    @BeforeEach
    void setUp() {
        service = mock(LibraryService.class);
        resolver = new BookAuthorResolver(service);
    }

    @Test
    @DisplayName("同一个作者的多本书只传一个 authorId：不 distinct 就是白查")
    void deduplicatesAuthorIds() {
        when(service.authorsByIds(List.of("a1"))).thenReturn(Map.of("a1", calvino));

        Map<Book, Author> resolved = resolver.author(List.of(city, winter));

        assertThat(resolved).hasSize(2);
        assertThat(resolved.values()).containsOnly(calvino);
        verify(service).authorsByIds(List.of("a1"));
    }

    @Test
    @DisplayName("每本书都有独立的 key：两本书指向同一作者也要各占一条")
    void mapsEveryBookIndividually() {
        when(service.authorsByIds(List.of("a1"))).thenReturn(Map.of("a1", calvino));

        Map<Book, Author> resolved = resolver.author(List.of(city, winter));

        assertThat(resolved.get(city)).isSameAs(calvino);
        assertThat(resolved.get(winter)).isSameAs(calvino);
    }

    @Test
    @DisplayName("作者数据坏了要报出是哪本书：抛异常而不是返回 null 让 data 整个消失")
    void failsLoudlyWhenAuthorMissing() {
        Book orphan = new Book("b9", "孤儿书", "a404", 2020, 100);
        when(service.authorsByIds(List.of("a404"))).thenReturn(Map.of());

        assertThatThrownBy(() -> resolver.author(List.of(orphan)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("b9")
                .hasMessageContaining("a404");
    }

    @Test
    @DisplayName("一批里只有一本坏的，也要整批失败：半成功比失败更难查")
    void failsWholeBatchWhenOneIsBroken() {
        Book orphan = new Book("b9", "孤儿书", "a404", 2020, 100);
        when(service.authorsByIds(List.of("a1", "a404"))).thenReturn(Map.of("a1", calvino));

        assertThatThrownBy(() -> resolver.author(List.of(city, orphan)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("b9");
    }

    @Test
    @DisplayName("空入参返回空 map，不查库")
    void returnsEmptyForNoBooks() {
        when(service.authorsByIds(List.of())).thenReturn(Map.of());

        assertThat(resolver.author(List.of())).isEmpty();
    }
}