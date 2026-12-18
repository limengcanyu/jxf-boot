package org.asura.graphql.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.asura.graphql.domain.Book;
import org.asura.graphql.domain.BookPage;
import org.springframework.stereotype.Repository;

/**
 * 内存书库。
 *
 * <p>用 {@link CopyOnWriteArrayList} 而不是 HashMap：分页要求顺序稳定，
 * 而写操作（新增图书）远少于读，复制整个数组的代价可以忽略。
 *
 * <p>三个 {@code AtomicInteger} 是**可观测性**，不是业务逻辑：GraphQL 最典型的性能事故是 N+1，
 * 而 N+1 从响应里看不出来（结果是对的，只是慢）。把"批量查了几次"暴露成 {@code stats} 查询，
 * 测试才能断言"三个作者的书只查了一次库"，而不是靠人肉数日志。
 */
@Repository
public class InMemoryBookRepository {

    private final List<Book> books = new CopyOnWriteArrayList<>();
    private final AtomicInteger batchCalls = new AtomicInteger();
    private final AtomicInteger singleCalls = new AtomicInteger();

    public Optional<Book> findById(String id) {
        singleCalls.incrementAndGet();
        return books.stream().filter(book -> book.id().equals(id)).findFirst();
    }

    public List<Book> findAll() {
        return List.copyOf(books);
    }

    public int count() {
        return books.size();
    }

    public BookPage findPage(int page, int size) {
        int total = books.size();
        // 偏移量必须用 long 算。page 只校验了 >= 1、没有上限，而 size 合法范围内最大 20：
        // page = 2_000_000_000 时 (page-1)*size 在 int 里溢出成负数，subList(负数, ...) 抛
        // IndexOutOfBoundsException，客户端拿到的是 INTERNAL_ERROR——一个纯参数问题被报成服务端 bug。
        // 用 long 之后这类页码自然落到"超出末页"，返回空页 + 正确的 total。
        long from = (long) (page - 1) * size;
        if (from >= total) {
            return new BookPage(List.of(), total, page, size);
        }
        int to = (int) Math.min(from + size, total);
        return new BookPage(books.subList((int) from, to), total, page, size);
    }

    /**
     * 批量按作者取书，{@code @BatchMapping} 的唯一入口。
     *
     * <p>空集合不计数：没有任何作者要查时不该算一次"批量调用"，
     * 否则统计会把 {@code authors} 这种不查书的查询也算进去。
     */
    public List<Book> findByAuthorIdIn(Collection<String> authorIds) {
        if (authorIds == null || authorIds.isEmpty()) {
            return List.of();
        }
        batchCalls.incrementAndGet();
        return books.stream().filter(book -> authorIds.contains(book.authorId())).toList();
    }

    public Book save(Book book) {
        books.add(book);
        return book;
    }

    /** 真实仓储由数据库生成 id；这里用短 UUID，避免"重启后 id 重复"这种内存实现的经典坑。 */
    public String nextId() {
        return "b-" + UUID.randomUUID().toString().substring(0, 8);
    }

    public int batchCalls() {
        return batchCalls.get();
    }

    public int singleCalls() {
        return singleCalls.get();
    }
}
