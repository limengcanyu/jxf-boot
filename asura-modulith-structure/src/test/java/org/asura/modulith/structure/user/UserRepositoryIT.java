package org.asura.modulith.structure.user;

import org.asura.test.container.AbstractMySQLIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 用户表访问，跑真实 MySQL（Testcontainers）。
 *
 * <p>这里不 mock {@link JdbcClient}：SQL 写错、列名拼错、自增主键取不到，mock 全都发现不了，
 * 而这正是这一层唯一的价值。建表脚本直接复用 {@code db/schema.sql}，和线上跑的是同一份 DDL。
 *
 * <p>用户名带随机后缀：整库被同一轮其它 IT 共用，写死 alice 会撞唯一键。
 */
class UserRepositoryIT extends AbstractMySQLIntegrationTest {

    private UserRepository repository;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                mysql().getJdbcUrl(), mysql().getUsername(), mysql().getPassword());
        new ResourceDatabasePopulator(new ClassPathResource("db/schema.sql")).execute(dataSource);

        repository = new UserRepository(JdbcClient.create(dataSource));
    }

    @Test
    @DisplayName("插入返回自增主键，回查字段一一对上")
    void insertAndFindBack() {
        String username = unique("alice");

        long id = repository.insert(username, "Alice");

        assertThat(id).isPositive();
        Optional<UserAccount> found = repository.findById(id);
        assertThat(found).isPresent();
        assertThat(found.get().username()).isEqualTo(username);
        assertThat(found.get().displayName()).isEqualTo("Alice");
    }

    @Test
    @DisplayName("两次插入拿到不同主键，不互相覆盖")
    void insertTwiceGivesDistinctIds() {
        String first = unique("bob");
        String second = unique("carol");

        long firstId = repository.insert(first, "Bob");
        long secondId = repository.insert(second, "Carol");

        assertThat(secondId).isNotEqualTo(firstId);
        assertThat(repository.countByUsername(first)).isEqualTo(1);
        assertThat(repository.countByUsername(second)).isEqualTo(1);
    }

    @Test
    @DisplayName("同名第二次插入被唯一键挡住，抛 DuplicateKeyException")
    void duplicateUsernameIsRejectedByDatabase() {
        String username = "dup-" + System.nanoTime();
        repository.insert(username, "第一个");

        // UserService 的"先 count 再 insert"在并发下会失效，这条是那个 catch 成立的前提
        assertThatThrownBy(() -> repository.insert(username, "第二个"))
                .isInstanceOf(DuplicateKeyException.class);
        assertThat(repository.countByUsername(username)).isEqualTo(1);
    }

    @Test
    @DisplayName("查不到的用户：findById 空 Optional，countByUsername 返回 0")
    void missingUser() {
        assertThat(repository.findById(-1L)).isEmpty();
        assertThat(repository.countByUsername(unique("nobody"))).isZero();
        assertThat(repository.existsById(-1L)).isFalse();
    }

    @Test
    @DisplayName("存在性判断按主键精确匹配")
    void existsById() {
        long id = repository.insert(unique("dave"), "Dave");

        assertThat(repository.existsById(id)).isTrue();
        assertThat(repository.existsById(-1L)).isFalse();
    }

    private static String unique(String prefix) {
        return prefix + "_" + UUID.randomUUID().toString().substring(0, 8);
    }
}