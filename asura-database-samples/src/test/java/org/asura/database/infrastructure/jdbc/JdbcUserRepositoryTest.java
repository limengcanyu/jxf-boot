package org.asura.database.infrastructure.jdbc;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

import org.asura.database.domain.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * JdbcClient 的调用契约：SQL 文案 + 命名参数 + 行映射。不连库，只钉住"发了什么、怎么读回"。
 */
class JdbcUserRepositoryTest {

    private JdbcClient client;

    private JdbcClient.StatementSpec statement;

    private JdbcClient.MappedQuerySpec<User> usersQuery;

    private JdbcClient.MappedQuerySpec<Long> countQuery;

    private JdbcUserRepository repository;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        client = mock(JdbcClient.class);
        statement = mock(JdbcClient.StatementSpec.class);
        usersQuery = mock(JdbcClient.MappedQuerySpec.class);
        countQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(client.sql(anyString())).thenReturn(statement);
        when(statement.param(anyString(), any())).thenReturn(statement);
        when(statement.query(any(RowMapper.class))).thenReturn(usersQuery);
        when(statement.query(Long.class)).thenReturn(countQuery);
        repository = new JdbcUserRepository(client);
    }

    @Test
    void findAllOrdersByIdAndMapsEveryRow() {
        when(usersQuery.list()).thenReturn(List.of(user(1L), user(2L)));

        assertThat(repository.findAll()).extracting(User::id).containsExactly(1L, 2L);
        verify(client).sql("SELECT id, name, age, email FROM sys_user ORDER BY id");
    }

    @Test
    void findByIdBindsNamedParameter() {
        when(usersQuery.optional()).thenReturn(Optional.of(user(1L)));

        assertThat(repository.findById(1L)).contains(user(1L));
        verify(statement).param("id", 1L);
    }

    @Test
    void findByEmailBindsNamedParameter() {
        when(usersQuery.optional()).thenReturn(Optional.empty());

        assertThat(repository.findByEmail("none@example.com")).isEmpty();
        verify(statement).param("email", "none@example.com");
    }

    @Test
    void findByEmailReturnsRow() {
        when(usersQuery.optional()).thenReturn(Optional.of(user(1L)));

        assertThat(repository.findByEmail("u1@example.com")).contains(user(1L));
    }

    @Test
    void insertBindsAllFourColumns() {
        when(statement.update()).thenReturn(1);

        assertThat(repository.insert(user(1L))).isEqualTo(1);
        verify(client).sql("INSERT INTO sys_user (id, name, age, email) VALUES (:id, :name, :age, :email)");
        verify(statement).param("id", 1L);
        verify(statement).param("email", "u1@example.com");
    }

    @Test
    void updateBindsAllFourColumns() {
        when(statement.update()).thenReturn(0);

        assertThat(repository.update(user(1L))).isZero();
        verify(statement).param("name", "张三");
        verify(statement).param("id", 1L);
    }

    @Test
    @DisplayName("改到 1 行就返回 1：返回 0 会被上层当成「用户不存在」")
    void updateReportsAffectedRows() {
        when(statement.update()).thenReturn(1);

        assertThat(repository.update(user(1L))).isEqualTo(1);
    }

    @Test
    void deleteAndCount() {
        when(statement.update()).thenReturn(1);
        when(countQuery.single()).thenReturn(3L);

        assertThat(repository.deleteById(2L)).isEqualTo(1);
        assertThat(repository.count()).isEqualTo(3L);
    }

    @Test
    void rowMapperReadsColumnsByLabel() throws SQLException {
        List<User> ignored = repository.findAll();
        assertThat(ignored).isEmpty();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<RowMapper<User>> captor = ArgumentCaptor.forClass(RowMapper.class);
        verify(statement).query(captor.capture());

        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("id")).thenReturn(7L);
        when(rs.getString("name")).thenReturn("张三");
        when(rs.getInt("age")).thenReturn(30);
        when(rs.getString("email")).thenReturn("u7@example.com");

        assertThat(captor.getValue().mapRow(rs, 0)).isEqualTo(user(7L));
    }

    private static User user(Long id) {
        return new User(id, "张三", 30, "u" + id + "@example.com");
    }
}
