package org.asura.database.infrastructure.jdbc;

import java.util.List;
import java.util.Optional;

import org.asura.database.domain.User;
import org.asura.database.domain.repository.UserRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * JDBC 实现：{@link JdbcClient}（Spring 6.1 起替代 {@code JdbcTemplate} 的流式 API）。
 *
 * <p>没有 ORM、没有映射注解、没有代码生成，SQL 与 Java 一一对应。这是四种写法里最直白的一种，
 * 也是唯一一种"看到什么 SQL 就执行什么 SQL"的写法。
 */
@Repository
@Profile("jdbc")
public class JdbcUserRepository implements UserRepository {

    private static final String COLUMNS = "id, name, age, email";

    private final JdbcClient jdbcClient;

    public JdbcUserRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public List<User> findAll() {
        return jdbcClient.sql("SELECT " + COLUMNS + " FROM sys_user ORDER BY id")
                .query(JdbcUserRepository::mapRow)
                .list();
    }

    @Override
    public Optional<User> findById(Long id) {
        return jdbcClient.sql("SELECT " + COLUMNS + " FROM sys_user WHERE id = :id")
                .param("id", id)
                .query(JdbcUserRepository::mapRow)
                .optional();
    }

    @Override
    public Optional<User> findByEmail(String email) {
        return jdbcClient.sql("SELECT " + COLUMNS + " FROM sys_user WHERE email = :email")
                .param("email", email)
                .query(JdbcUserRepository::mapRow)
                .optional();
    }

    @Override
    public int insert(User user) {
        return jdbcClient.sql("INSERT INTO sys_user (" + COLUMNS + ") VALUES (:id, :name, :age, :email)")
                .param("id", user.id())
                .param("name", user.name())
                .param("age", user.age())
                .param("email", user.email())
                .update();
    }

    @Override
    public int update(User user) {
        return jdbcClient.sql("UPDATE sys_user SET name = :name, age = :age, email = :email WHERE id = :id")
                .param("name", user.name())
                .param("age", user.age())
                .param("email", user.email())
                .param("id", user.id())
                .update();
    }

    @Override
    public int deleteById(Long id) {
        return jdbcClient.sql("DELETE FROM sys_user WHERE id = :id").param("id", id).update();
    }

    @Override
    public long count() {
        return jdbcClient.sql("SELECT COUNT(*) FROM sys_user").query(Long.class).single();
    }

    private static User mapRow(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new User(rs.getLong("id"), rs.getString("name"), rs.getInt("age"), rs.getString("email"));
    }
}
