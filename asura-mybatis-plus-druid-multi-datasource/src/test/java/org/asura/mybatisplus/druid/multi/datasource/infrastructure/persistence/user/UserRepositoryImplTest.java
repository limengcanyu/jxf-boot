package org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.user;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.asura.mybatisplus.druid.multi.datasource.domain.User;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.user.converter.UserConverter;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.user.entity.UserEntity;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.user.mapper.UserMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserRepositoryImplTest {

    private final UserMapper mapper = mock(UserMapper.class);

    private final UserRepositoryImpl repository = new UserRepositoryImpl(mapper, new UserConverter());

    @Test
    @DisplayName("findById 命中/未命中")
    void findById() {
        when(mapper.selectById(1L)).thenReturn(entity(1L, "alice", 2));
        when(mapper.selectById(2L)).thenReturn(null);

        assertThat(repository.findById(1L)).map(User::username).contains("alice");
        assertThat(repository.findById(2L)).isEmpty();
    }

    @Test
    @DisplayName("findByUsername 命中/未命中")
    void findByUsername() {
        when(mapper.selectOne(any())).thenReturn(entity(1L, "alice", 0));

        Optional<User> found = repository.findByUsername("alice");

        assertThat(found).map(User::displayName).contains("爱丽丝");

        when(mapper.selectOne(any())).thenReturn(null);
        assertThat(repository.findByUsername("ghost")).isEmpty();
    }

    @Test
    @DisplayName("findAll 映射成领域对象")
    void findAll() {
        when(mapper.selectList(any())).thenReturn(List.of(entity(1L, "alice", 0), entity(2L, "bob", 2)));

        assertThat(repository.findAll()).extracting(User::username).containsExactly("alice", "bob");
    }

    @Test
    @DisplayName("计数 +1 / -1 都用 update(null, wrapper)，返回受影响行数")
    void orderCountUpdates() {
        when(mapper.update(isNull(), any())).thenReturn(1);

        assertThat(repository.incrementOrderCount(1L)).isEqualTo(1);
        assertThat(repository.decrementOrderCount(1L)).isEqualTo(1);

        verify(mapper, org.mockito.Mockito.times(2)).update(isNull(), any());
    }

    private static UserEntity entity(Long id, String username, Integer orderCount) {
        UserEntity entity = new UserEntity();
        entity.setId(id);
        entity.setUsername(username);
        entity.setDisplayName("爱丽丝");
        entity.setOrderCount(orderCount);
        entity.setCreatedAt(Instant.EPOCH);
        return entity;
    }

}