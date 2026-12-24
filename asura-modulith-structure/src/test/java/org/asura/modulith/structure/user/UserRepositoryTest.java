package org.asura.modulith.structure.user;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.KeyHolder;

import java.sql.ResultSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 用户仓储的 SQL 拼装与列映射（不连库）。
 *
 * <p>真库行为在 {@code UserRepositoryIT} 上验；这里钉的是"计数为 null 时不能当成 1"和
 * "拿不到自增主键必须失败"这两类只在异常数据下才暴露的坑。
 */
class UserRepositoryTest {

    private JdbcClient jdbc;
    private JdbcClient.StatementSpec spec;
    private UserRepository repository;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcClient.class);
        spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(anyString(), any())).thenReturn(spec);
        repository = new UserRepository(jdbc);
    }

    @Test
    @DisplayName("插入：用户名与显示名都绑定，自增主键取回")
    void insertReturnsGeneratedKey() {
        when(spec.update(any(KeyHolder.class), any(String[].class))).thenAnswer(invocation -> {
            KeyHolder keyHolder = invocation.getArgument(0);
            keyHolder.getKeyList().add(new HashMap<>(Map.of("id", 11L)));
            return 1;
        });

        assertThat(repository.insert("alice", "Alice")).isEqualTo(11L);
        verify(spec).param("username", "alice");
        verify(spec).param("displayName", "Alice");
    }

    @Test
    @DisplayName("插入后拿不到主键：抛异常，不能把 0 当用户 id 继续")
    void insertFailsWithoutKey() {
        when(spec.update(any(KeyHolder.class), any(String[].class))).thenReturn(1);

        assertThatThrownBy(() -> repository.insert("alice", "Alice"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("自增主键");
    }

    @Test
    @DisplayName("存在性：count 为 0 / null 都算不存在")
    void existsByIdTreatsNullCountAsMissing() {
        @SuppressWarnings("unchecked")
        JdbcClient.MappedQuerySpec<Integer> mapped = mock(JdbcClient.MappedQuerySpec.class);
        when(spec.query(Integer.class)).thenReturn(mapped);

        when(mapped.single()).thenReturn(1);
        assertThat(repository.existsById(1L)).isTrue();

        when(mapped.single()).thenReturn(0);
        assertThat(repository.existsById(1L)).isFalse();

        when(mapped.single()).thenReturn(null);
        assertThat(repository.existsById(1L)).isFalse();
    }

    @Test
    @DisplayName("按用户名计数：null 归一成 0，避免注册时 NPE")
    void countByUsernameNormalizesNull() {
        @SuppressWarnings("unchecked")
        JdbcClient.MappedQuerySpec<Integer> mapped = mock(JdbcClient.MappedQuerySpec.class);
        when(spec.query(Integer.class)).thenReturn(mapped);

        when(mapped.single()).thenReturn(null);
        assertThat(repository.countByUsername("alice")).isZero();

        when(mapped.single()).thenReturn(2);
        assertThat(repository.countByUsername("alice")).isEqualTo(2);
    }

    @Test
    @DisplayName("按 id 查到人时必须把 Optional 里那一行还回去：返回空 Optional 会让登录接口报「用户不存在」")
    void findByIdReturnsRow() throws Exception {
        @SuppressWarnings("unchecked")
        JdbcClient.MappedQuerySpec<UserAccount> mapped = mock(JdbcClient.MappedQuerySpec.class);
        when(spec.query(any(RowMapper.class))).thenReturn(mapped);
        when(mapped.optional()).thenReturn(Optional.of(new UserAccount(9L, "alice", "爱丽丝")));

        assertThat(repository.findById(9L)).contains(new UserAccount(9L, "alice", "爱丽丝"));
    }

    @Test
    @DisplayName("按 id 查：列映射字段顺序正确，查不到返回空 Optional")
    void findByIdMapsColumns() throws Exception {
        @SuppressWarnings("unchecked")
        JdbcClient.MappedQuerySpec<UserAccount> mapped = mock(JdbcClient.MappedQuerySpec.class);
        when(spec.query(any(RowMapper.class))).thenReturn(mapped);
        when(mapped.optional()).thenReturn(Optional.empty());

        assertThat(repository.findById(9L)).isEmpty();

        org.mockito.ArgumentCaptor<RowMapper<UserAccount>> captor =
                org.mockito.ArgumentCaptor.forClass(RowMapper.class);
        verify(spec).query(captor.capture());

        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("id")).thenReturn(9L);
        when(rs.getString("username")).thenReturn("alice");
        when(rs.getString("display_name")).thenReturn("Alice");

        assertThat(captor.getValue().mapRow(rs, 0)).isEqualTo(new UserAccount(9L, "alice", "Alice"));
    }
}