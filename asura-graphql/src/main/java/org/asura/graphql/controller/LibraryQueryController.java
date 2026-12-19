package org.asura.graphql.controller;

import java.util.List;

import org.asura.graphql.controller.dto.StatsResponse;
import org.asura.graphql.domain.Author;
import org.asura.graphql.domain.Book;
import org.asura.graphql.domain.BookPage;
import org.asura.graphql.service.LibraryService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;

/**
 * 查询入口。
 *
 * <p>用 {@code @Controller} 而不是 {@code @RestController}：这里的返回值要交给 GraphQL 引擎做字段裁剪，
 * 由它序列化成单个 {@code {data: ...}} 响应；加 {@code @ResponseBody} 只会绕开这一层。
 *
 * <p>方法名与 schema 字段名一致时可以省略 {@code @QueryMapping} 的值；这里显式写出来，
 * 是因为字段改名时希望编译期就能看到"这里要跟着改"。
 */
@Controller
public class LibraryQueryController {

    private final LibraryService libraryService;

    public LibraryQueryController(LibraryService libraryService) {
        this.libraryService = libraryService;
    }

    @QueryMapping("book")
    public Book book(@Argument String id) {
        return libraryService.book(id);
    }

    /**
     * 分页查询。参数用 {@code Integer} 而不是 {@code int}：
     * 客户端不传时绑定进来的是 {@code null}，用基本类型会直接 NPE，而 schema 里的默认值并不总是被引擎填上。
     */
    @QueryMapping("books")
    public BookPage books(@Argument Integer page, @Argument Integer size) {
        return libraryService.books(page, size);
    }

    @QueryMapping("author")
    public Author author(@Argument String id) {
        return libraryService.author(id);
    }

    @QueryMapping("authors")
    public List<Author> authors() {
        return libraryService.authors();
    }

    @QueryMapping("stats")
    public StatsResponse stats() {
        return libraryService.stats();
    }
}
