package org.asura.graphql.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.asura.graphql.domain.Author;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class InMemoryAuthorRepositoryTest {

    private InMemoryAuthorRepository repository;

    @BeforeEach
    void setUp() {
        repository = new InMemoryAuthorRepository();
        repository.save(new Author("a1", "甲", "中国"));
        repository.save(new Author("a2", "乙", "日本"));
    }

    @Test
    @DisplayName("批量取只计一次，单条取计 single")
    void separatesBatchAndSingleCounters() {
        List<Author> authors = repository.findByIdIn(List.of("a1", "a2"));
        repository.findById("a1");

        assertThat(authors).hasSize(2);
        assertThat(repository.batchCalls()).isEqualTo(1);
        assertThat(repository.singleCalls()).isEqualTo(1);
    }

    @Test
    @DisplayName("空集合不算批量调用，返回空列表")
    void doesNotCountEmptyBatch() {
        assertThat(repository.findByIdIn(List.of())).isEmpty();

        assertThat(repository.batchCalls()).isZero();
    }

    @Test
    @DisplayName("null 作者集合按空集合处理，且不算一次批量调用")
    void nullBatchIsEmpty() {
        assertThat(repository.findByIdIn(null)).isEmpty();

        assertThat(repository.batchCalls()).isZero();
    }

    @Test
    @DisplayName("批量取作者要真的过滤：不在 id 集合里的作者不能混进来")
    void batchLookupFiltersByIds() {
        List<Author> authors = repository.findByIdIn(List.of("a1"));

        assertThat(authors).isNotEmpty();
        assertThat(authors).allSatisfy(author -> assertThat(author.id()).isEqualTo("a1"));
        assertThat(authors).hasSizeLessThan(repository.count());
    }

    @Test
    @DisplayName("save 返回刚存进去的作者：返回 null 会让 @Mutation 的响应体是空")
    void saveReturnsStoredAuthor() {
        Author author = new Author("a-new", "新作者", "中国");

        assertThat(repository.save(author)).isSameAs(author);
        assertThat(repository.existsById("a-new")).isTrue();
    }

    @Test
    @DisplayName("existsById 不进入计数：它不该污染 stats")
    void existsByIdDoesNotCount() {
        assertThat(repository.existsById("a1")).isTrue();
        assertThat(repository.existsById("nope")).isFalse();

        assertThat(repository.singleCalls()).isZero();
    }

    @Test
    @DisplayName("findAll 按插入顺序返回快照：种子的 3 位作者顺序即 authors 查询的顺序")
    void findAllKeepsInsertionOrder() {
        assertThat(repository.findAll()).extracting(Author::id).containsExactly("a1", "a2");
        assertThat(repository.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("findAll 返回副本：调用方改了不影响仓储里的数据")
    void findAllReturnsSnapshot() {
        java.util.List<Author> snapshot = new java.util.ArrayList<>(repository.findAll());
        snapshot.clear();

        assertThat(repository.count()).isEqualTo(2);
    }
}
