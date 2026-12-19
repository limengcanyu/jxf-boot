package org.asura.modulith.structure.user;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * 用户表访问。
 * <p>
 * 用 {@link JdbcClient} 而不是 ORM：示例的重点是模块边界，
 * 多一层映射只会在读代码时增加噪音。
 */
@Repository
public class UserRepository {

    private final JdbcClient jdbc;

    public UserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long insert(String username, String displayName) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.sql("INSERT INTO app_user (username, display_name) VALUES (:username, :displayName)")
                .param("username", username)
                .param("displayName", displayName)
                .update(keyHolder, "id");
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("插入用户后没有拿到自增主键");
        }
        return key.longValue();
    }

    public boolean existsById(long id) {
        Integer count = jdbc.sql("SELECT COUNT(1) FROM app_user WHERE id = :id")
                .param("id", id)
                .query(Integer.class)
                .single();
        return count != null && count > 0;
    }

    public Optional<UserAccount> findById(long id) {
        return jdbc.sql("SELECT id, username, display_name FROM app_user WHERE id = :id")
                .param("id", id)
                .query((rs, rowNum) -> new UserAccount(rs.getLong("id"), rs.getString("username"),
                        rs.getString("display_name")))
                .optional();
    }

    public int countByUsername(String username) {
        Integer count = jdbc.sql("SELECT COUNT(1) FROM app_user WHERE username = :username")
                .param("username", username)
                .query(Integer.class)
                .single();
        return count == null ? 0 : count;
    }
}
