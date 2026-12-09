package org.asura.graphql.service;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.asura.graphql.api.dto.StatsResponse;
import org.asura.graphql.domain.Author;
import org.asura.graphql.domain.Book;
import org.asura.graphql.domain.BookPage;
import org.asura.graphql.repository.InMemoryAuthorRepository;
import org.asura.graphql.repository.InMemoryBookRepository;
import org.asura.graphql.service.dto.AddBookCommand;
import org.asura.graphql.support.exception.AuthorNotFoundException;
import org.asura.graphql.support.exception.BookNotFoundException;
import org.springframework.stereotype.Service;

/**
 * 书库业务。
 *
 * <p>分页与新增的校验都放在这里，不放在 GraphQL 控制器里：控制器只负责"把 schema 参数递进来"，
 * 换个协议（REST、gRPC）时这一层的规则应该原样复用。
 */
@Service
public class LibraryService {

    /** 单页上限。没有上限就等于给客户端一个 {@code size=100000} 的 DoS 入口。 */
    public static final int MAX_PAGE_SIZE = 20;

    private final InMemoryAuthorRepository authorRepository;
    private final InMemoryBookRepository bookRepository;

    public LibraryService(InMemoryAuthorRepository authorRepository, InMemoryBookRepository bookRepository) {
        this.authorRepository = authorRepository;
        this.bookRepository = bookRepository;
    }

    public Book book(String id) {
        return bookRepository.findById(id).orElseThrow(() -> new BookNotFoundException(id));
    }

    public Author author(String id) {
        return authorRepository.findById(id).orElseThrow(() -> new AuthorNotFoundException(id));
    }

    public List<Author> authors() {
        return authorRepository.findAll();
    }

    public BookPage books(Integer page, Integer size) {
        int resolvedPage = page == null ? 1 : page;
        int resolvedSize = size == null ? 3 : size;
        if (resolvedPage < 1) {
            throw new IllegalArgumentException("page 必须 >= 1，收到 " + resolvedPage);
        }
        if (resolvedSize < 1 || resolvedSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("size 必须在 1.." + MAX_PAGE_SIZE + " 之间，收到 " + resolvedSize);
        }
        return bookRepository.findPage(resolvedPage, resolvedSize);
    }

    public Book addBook(AddBookCommand command) {
        if (!authorRepository.existsById(command.authorId())) {
            throw new AuthorNotFoundException(command.authorId());
        }
        // 字段合法性由 Book 的紧凑构造器负责，这里不重复校验
        Book created = new Book(bookRepository.nextId(), command.title(), command.authorId(),
                command.year(), command.priceCents());
        return bookRepository.save(created);
    }

    /**
     * 一次查询取回多个作者的书，按 authorId 分组。
     *
     * <p>返回值是 {@code Map<String, List<Book>>} 而不是 {@code List<Book>}：
     * DataLoader 层要按 key 把结果分发回各自的父对象，分组在校验通过的边界上做完，
     * 比让每个调用方自己 groupBy 更不容易出错。
     */
    public Map<String, List<Book>> booksByAuthorIds(Collection<String> authorIds) {
        Map<String, List<Book>> grouped = new LinkedHashMap<>();
        for (Book book : bookRepository.findByAuthorIdIn(authorIds)) {
            grouped.computeIfAbsent(book.authorId(), key -> new java.util.ArrayList<>()).add(book);
        }
        return grouped;
    }

    public Map<String, Author> authorsByIds(Collection<String> authorIds) {
        Map<String, Author> byId = new LinkedHashMap<>();
        for (Author author : authorRepository.findByIdIn(authorIds)) {
            byId.put(author.id(), author);
        }
        return byId;
    }

    public StatsResponse stats() {
        return new StatsResponse(bookRepository.count(), bookRepository.batchCalls(),
                bookRepository.singleCalls(), authorRepository.batchCalls(),
                authorRepository.singleCalls());
    }
}
