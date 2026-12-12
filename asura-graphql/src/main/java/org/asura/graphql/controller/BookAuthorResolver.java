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
 * {@code Book.author} 的解析器。
 *
 * <p>反方向的关联同样会 N+1：{@code books { author { name } }} 里每本书都去查一次作者。
 * 所以这里也用 {@code @BatchMapping} —— N+1 不是一个方向的问题，是两个方向都要处理。
 */
@Controller
public class BookAuthorResolver {

    private final LibraryService libraryService;

    public BookAuthorResolver(LibraryService libraryService) {
        this.libraryService = libraryService;
    }

    @BatchMapping(typeName = "Book", field = "author")
    public Map<Book, Author> author(List<Book> books) {
        Map<String, Author> byId = libraryService.authorsByIds(
                books.stream().map(Book::authorId).distinct().toList());

        Map<Book, Author> resolved = new LinkedHashMap<>();
        for (Book book : books) {
            Author author = byId.get(book.authorId());
            if (author == null) {
                // schema 声明 author: Author!，返回 null 会让整个响应变成 data=null，
                // 与其让客户端看到一个语焉不详的非空违约错误，不如在这里说清楚是哪本书的数据坏了
                throw new IllegalStateException("书籍 " + book.id() + " 的 authorId " + book.authorId() + " 不存在");
            }
            resolved.put(book, author);
        }
        return resolved;
    }
}
