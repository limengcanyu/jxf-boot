package org.asura.batch.infrastructure.jdbc;

import java.util.List;

import org.asura.batch.domain.Person;
import org.asura.batch.domain.repository.PersonRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * JdbcClient 实现。导入结果按 {@code person_id} 排序，保证接口返回顺序稳定，便于断言。
 */
@Repository
public class JdbcPersonRepository implements PersonRepository {

    private final JdbcClient jdbcClient;

    public JdbcPersonRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public List<Person> findAll() {
        return jdbcClient.sql("SELECT first_name, last_name, age FROM person ORDER BY person_id")
                .query((rs, rowNum) -> new Person(
                        rs.getString("first_name"),
                        rs.getString("last_name"),
                        rs.getInt("age")))
                .list();
    }

    @Override
    public long count() {
        Long count = jdbcClient.sql("SELECT COUNT(*) FROM person").query(Long.class).single();
        return count == null ? 0L : count;
    }
}
