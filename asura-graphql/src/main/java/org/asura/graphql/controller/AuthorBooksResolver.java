package org.asura.graphql.controller;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.asura.graphql.domain.Author;
import org.asura.graphql.domain.Book;
import org.asura.graphql.service.LibraryService;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.stereotype.Controller;

/**
 * {@code Author.books} 的解析器 —— 这个模块最重要的一段代码。
 *
 * <p>如果这里写成普通的 {@code @SchemaMapping}，每次解析一个作者的 books 就会查一次库：
 * 10 个作者 = 10 次查询，就是常说的 N+1。{@code @BatchMapping} 会把同一次请求里需要的所有父对象
 * 攒起来，一次性传入，因此只需要一次查询。
 *
 * <p>返回值必须是 {@code Map<父对象, 子列表>}，而不是 {@code List<子对象>}：
 * 引擎要靠这个 Map 把结果分发给各自的父对象。父对象用 record（自带 equals/hashCode）才能按值匹配。
 */
@Controller
public class AuthorBooksResolver {

    private final LibraryService libraryService;

    public AuthorBooksResolver(LibraryService libraryService) {
        this.libraryService = libraryService;
    }

    @BatchMapping(typeName = "Author", field = "books")
    public Map<Author, List<Book>> books(List<Author> authors) {
        Map<String, List<Book>> grouped = libraryService.booksByAuthorIds(
                authors.stream().map(Author::id).toList());

        Map<Author, List<Book>> resolved = new LinkedHashMap<>();
        for (Author author : authors) {
            resolved.put(author, grouped.getOrDefault(author.id(), List.of()));
        }
        return resolved;
    }
}
