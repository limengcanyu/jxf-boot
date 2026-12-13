package org.asura.modulith.structure.user;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import org.h2.jdbcx.JdbcDataSource;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 用户表访问，跑真实 H2（MODE=MySQL，和 application.yaml 一致）。
 *
 * <p>这里不 mock {@link JdbcClient}：SQL 写错、列名拼错、自增主键取不到，mock 全都发现不了，
 * 而这正是这一层唯一的价值。内存库建表脚本直接复用 {@code db/schema.sql}，
 * 和线上跑的是同一份 DDL。
 */
class UserRepositoryTest {

    private UserRepository repository;

    @BeforeEach
    void setUp() {
        JdbcDataSource dataSource = new JdbcDataSource();
        // 每个用例一个独立库，避免自增 id 相互影响
        dataSource.setURL("jdbc:h2:mem:user-" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("");
        new ResourceDatabasePopulator(new ClassPathResource("db/schema.sql")).execute(dataSource);

        repository = new UserRepository(JdbcClient.create(dataSource));
    }

    @Test
    @DisplayName("插入返回自增主键，回查字段一一对上")
    void insertAndFindBack() {
        long id = repository.insert("alice", "Alice");

        assertThat(id).isPositive();
        Optional<UserAccount> found = repository.findById(id);
        assertThat(found).isPresent();
        assertThat(found.get().username()).isEqualTo("alice");
        assertThat(found.get().displayName()).isEqualTo("Alice");
    }

    @Test
    @DisplayName("两次插入拿到不同主键，不互相覆盖")
    void insertTwiceGivesDistinctIds() {
        long first = repository.insert("bob", "Bob");
        long second = repository.insert("carol", "Carol");

        assertThat(second).isNotEqualTo(first);
        assertThat(repository.countByUsername("bob")).isEqualTo(1);
        assertThat(repository.countByUsername("carol")).isEqualTo(1);
    }

    @Test
    @DisplayName("查不到的用户：findById 空 Optional，countByUsername 返回 0")
    void missingUser() {
        assertThat(repository.findById(9999L)).isEmpty();
        assertThat(repository.countByUsername("nobody")).isZero();
        assertThat(repository.existsById(9999L)).isFalse();
    }

    @Test
    @DisplayName("存在性判断按主键精确匹配")
    void existsById() {
        long id = repository.insert("dave", "Dave");

        assertThat(repository.existsById(id)).isTrue();
        assertThat(repository.existsById(id + 1)).isFalse();
    }
}