package org.asura.mybatis.plus.service;

import org.asura.mybatis.plus.domain.User;
import org.asura.mybatis.plus.domain.UserStatus;
import org.asura.mybatis.plus.domain.repository.UserRepository;
import org.asura.mybatis.plus.exception.ConflictException;
import org.asura.mybatis.plus.exception.UserNotFoundException;
import org.asura.mybatis.plus.service.dto.CreateUserCommand;
import org.asura.mybatis.plus.service.dto.PageResult;
import org.asura.mybatis.plus.service.dto.UpdateUserCommand;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 用户用例的事务边界。
 * <p>
 * 这里要守的是"服务层替领域对象补的那几件事"：先查重再插入、找不到就 404、
 * 状态切换先读后写。领域规则本身在 {@code UserTest} 里，别在这重复测。
 */
class UserServiceTest {

    private final UserRepository userRepository = mock(UserRepository.class);

    private final UserService service = new UserService(userRepository);

    @Test
    void createRejectsDuplicateUsernameBeforeTouchingTheDatabase() {
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(user(1L, "alice", UserStatus.ACTIVE)));

        assertThatThrownBy(() -> service.create(new CreateUserCommand("alice", 28, "alice@example.com")))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("已被占用");
        verify(userRepository, never()).save(any());
    }

    @Test
    void createSavesRegisteredUser() {
        when(userRepository.findByUsername("alice")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User candidate = invocation.getArgument(0);
            return User.reconstruct(1L, candidate.username(), candidate.age(), candidate.email(),
                    candidate.status(), 0L, LocalDateTime.now(), LocalDateTime.now());
        });

        User created = service.create(new CreateUserCommand("alice", 28, "alice@example.com"));

        assertThat(created.id()).isEqualTo(1L);
        assertThat(created.status()).isEqualTo(UserStatus.ACTIVE);
    }

    @Test
    void createStillValidatesDomainRules() {
        when(userRepository.findByUsername("al")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(new CreateUserCommand("al", 28, "alice@example.com")))
                .isInstanceOf(org.asura.mybatis.plus.exception.BadRequestException.class);
        verify(userRepository, never()).save(any());
    }

    @Test
    void requireMissingUserIsNotFound() {
        when(userRepository.findById(404L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.require(404L))
                .isInstanceOf(UserNotFoundException.class)
                .hasMessageContaining("404");
    }

    @Test
    void searchAndSummariesDelegateWithSameParameters() {
        when(userRepository.search("ali", UserStatus.ACTIVE, 2, 10))
                .thenReturn(new PageResult<>(List.of(), 2, 10, 0));

        assertThat(service.search("ali", UserStatus.ACTIVE, 2, 10).page()).isEqualTo(2);

        when(userRepository.searchSummaries("ali", 2, 10))
                .thenReturn(new PageResult<>(List.of(new UserRepository.UserSummary(1L, "alice", 28, 2)), 2, 10, 1));

        assertThat(service.summaries("ali", 2, 10).items()).singleElement()
                .extracting(UserRepository.UserSummary::addressCount).isEqualTo(2L);
    }

    @Test
    void updateProfilePersistsChangedFields() {
        User existing = user(1L, "alice", UserStatus.ACTIVE);
        when(userRepository.findById(1L)).thenReturn(Optional.of(existing));
        when(userRepository.save(existing)).thenReturn(existing);

        User updated = service.updateProfile(1L, new UpdateUserCommand(30, "alice2@example.com"));

        assertThat(updated.age()).isEqualTo(30);
        assertThat(updated.email()).isEqualTo("alice2@example.com");
    }

    @Test
    void updateProfileOfMissingUserIsNotFound() {
        when(userRepository.findById(9L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.updateProfile(9L, new UpdateUserCommand(30, "a@example.com")))
                .isInstanceOf(UserNotFoundException.class);
    }

    @Test
    void changeStatusTogglesAndPersists() {
        User existing = user(1L, "alice", UserStatus.ACTIVE);
        when(userRepository.findById(1L)).thenReturn(Optional.of(existing));
        when(userRepository.save(existing)).thenReturn(existing);

        User disabled = service.changeStatus(1L, false);
        assertThat(disabled.status()).isEqualTo(UserStatus.DISABLED);

        User enabled = service.changeStatus(1L, true);
        assertThat(enabled.status()).isEqualTo(UserStatus.ACTIVE);
    }

    @Test
    void changeStatusRejectsNoOpTransitions() {
        User disabled = user(1L, "alice", UserStatus.DISABLED);
        when(userRepository.findById(1L)).thenReturn(Optional.of(disabled));

        assertThatThrownBy(() -> service.changeStatus(1L, false))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("已处于禁用");
    }

    @Test
    void deleteRemovesExistingUser() {
        when(userRepository.findById(1L)).thenReturn(Optional.of(user(1L, "alice", UserStatus.ACTIVE)));
        when(userRepository.deleteById(1L)).thenReturn(true);

        service.delete(1L);

        verify(userRepository).deleteById(1L);
    }

    @Test
    void deleteReportsNotFoundWhenNothingWasDeleted() {
        when(userRepository.findById(1L)).thenReturn(Optional.of(user(1L, "alice", UserStatus.ACTIVE)));
        when(userRepository.deleteById(1L)).thenReturn(false);

        assertThatThrownBy(() -> service.delete(1L))
                .isInstanceOf(UserNotFoundException.class);
    }

    private static User user(Long id, String username, UserStatus status) {
        LocalDateTime now = LocalDateTime.of(2024, 5, 1, 10, 0);
        return User.reconstruct(id, username, 28, username + "@example.com", status, 0L, now, now);
    }
}