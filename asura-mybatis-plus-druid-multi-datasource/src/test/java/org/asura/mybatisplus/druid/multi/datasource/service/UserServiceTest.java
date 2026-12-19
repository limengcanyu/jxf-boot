package org.asura.mybatisplus.druid.multi.datasource.service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.asura.mybatisplus.druid.multi.datasource.domain.User;
import org.asura.mybatisplus.druid.multi.datasource.domain.repository.UserRepository;
import org.asura.mybatisplus.druid.multi.datasource.exception.ResourceNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserServiceTest {

    private final UserRepository repository = mock(UserRepository.class);

    private final UserService service = new UserService(repository);

    @Test
    @DisplayName("findAll 原样返回仓储结果")
    void findAllDelegates() {
        List<User> users = List.of(new User(1L, "alice", "爱丽丝", 0, Instant.EPOCH));
        when(repository.findAll()).thenReturn(users);

        assertThat(service.findAll()).isSameAs(users);
    }

    @Test
    @DisplayName("require 存在时返回，缺失时抛 404")
    void requireOrThrow() {
        User alice = new User(1L, "alice", "爱丽丝", 0, Instant.EPOCH);
        when(repository.findById(1L)).thenReturn(Optional.of(alice));
        when(repository.findById(2L)).thenReturn(Optional.empty());

        assertThat(service.require(1L)).isSameAs(alice);
        assertThatThrownBy(() -> service.require(2L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("用户 不存在：2");
    }

    @Test
    @DisplayName("计数 +1 影响 0 行说明用户被删了，抛 404")
    void incrementMissingUserFails() {
        when(repository.incrementOrderCount(9L)).thenReturn(0);

        assertThatThrownBy(() -> service.incrementOrderCount(9L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("计数 +1 成功不抛异常")
    void incrementExistingUser() {
        when(repository.incrementOrderCount(1L)).thenReturn(1);

        service.incrementOrderCount(1L);

        verify(repository).incrementOrderCount(1L);
    }

    @Test
    @DisplayName("补偿接口把影响行数翻译成 boolean：0 行就是没落地")
    void decrementReportsWhetherAnyRowWasTouched() {
        when(repository.decrementOrderCount(1L)).thenReturn(1);
        when(repository.decrementOrderCount(2L)).thenReturn(0);

        assertThat(service.decrementOrderCount(1L)).isTrue();
        // 用户行已经被删掉时不能报“补偿成功”，否则 Saga 的账永远对不上
        assertThat(service.decrementOrderCount(2L)).isFalse();

        verify(repository, never()).incrementOrderCount(1L);
    }

}