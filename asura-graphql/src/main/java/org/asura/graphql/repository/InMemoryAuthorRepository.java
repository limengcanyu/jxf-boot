package org.asura.graphql.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.asura.graphql.domain.Author;
import org.springframework.stereotype.Repository;

/** 内存作者库。计数规则与 {@link InMemoryBookRepository} 一致：批量取计数，单条取计数。 */
@Repository
public class InMemoryAuthorRepository {

    private final List<Author> authors = new CopyOnWriteArrayList<>();
    private final AtomicInteger singleCalls = new AtomicInteger();
    private final AtomicInteger batchCalls = new AtomicInteger();

    public Optional<Author> findById(String id) {
        singleCalls.incrementAndGet();
        return authors.stream().filter(author -> author.id().equals(id)).findFirst();
    }

    public List<Author> findAll() {
        return List.copyOf(authors);
    }

    public boolean existsById(String id) {
        return authors.stream().anyMatch(author -> author.id().equals(id));
    }

    public int count() {
        return authors.size();
    }

    public List<Author> findByIdIn(Collection<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        batchCalls.incrementAndGet();
        return authors.stream().filter(author -> ids.contains(author.id())).toList();
    }

    public Author save(Author author) {
        authors.add(author);
        return author;
    }

    public int singleCalls() {
        return singleCalls.get();
    }

    public int batchCalls() {
        return batchCalls.get();
    }
}
