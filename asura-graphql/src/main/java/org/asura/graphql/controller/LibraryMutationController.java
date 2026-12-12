package org.asura.graphql.controller;

import org.asura.graphql.controller.dto.AddBookInput;
import org.asura.graphql.domain.Book;
import org.asura.graphql.service.LibraryService;
import org.asura.graphql.service.dto.AddBookCommand;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.stereotype.Controller;

/** 写入口。input → Command 的转换只在这一层做，服务层不认识 GraphQL 的输入对象。 */
@Controller
public class LibraryMutationController {

    private final LibraryService libraryService;

    public LibraryMutationController(LibraryService libraryService) {
        this.libraryService = libraryService;
    }

    @MutationMapping("addBook")
    public Book addBook(@Argument AddBookInput input) {
        if (input == null) {
            throw new IllegalArgumentException("input 不能为空");
        }
        return libraryService.addBook(new AddBookCommand(
                input.title(), input.authorId(), input.year(), input.priceCents()));
    }
}
