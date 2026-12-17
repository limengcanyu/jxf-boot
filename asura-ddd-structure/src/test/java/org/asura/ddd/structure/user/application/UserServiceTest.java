package org.asura.ddd.structure.user.application;

import org.asura.ddd.structure.user.application.dto.RegisterUserCommand;
import org.asura.ddd.structure.user.application.dto.UpdateUserProfileCommand;
import org.asura.ddd.structure.user.domain.exception.DuplicateAccountException;
import org.asura.ddd.structure.user.domain.exception.UserNotFoundException;
import org.asura.ddd.structure.user.domain.model.Address;
import org.asura.ddd.structure.user.domain.model.PhoneNumber;
import org.asura.ddd.structure.user.domain.model.User;
import org.asura.ddd.structure.user.domain.repository.UserRepository;
import org.asura.ddd.structure.shared.exception.ConflictException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;

/**
 * 用户应用服务：唯一性检查、资料更新、启停用，以及"禁用账号不能下单"这个对外契约。
 */
class UserServiceTest {

    private static final Address ADDRESS = new Address("浙江省", "杭州市", "西湖区", "文三路 100 号", "310000");

    private UserRepository repository;
    private UserService service;

    @BeforeEach
    void setUp() {
        repository = mock(UserRepository.class);
        service = new UserService(repository);
        when(repository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void registerSavesEnabledUserWithGeneratedId() {
        when(repository.findByUsername("alice")).thenReturn(Optional.empty());
        when(repository.findByEmail("alice@example.com")).thenReturn(Optional.empty());

        User user = service.register(command("alice", "alice@example.com"));

        assertThat(user.id()).isNotBlank();
        assertThat(user.enabled()).isTrue();
        assertThat(user.username()).isEqualTo("alice");
        verify(repository).save(user);
    }

    @Test
    void registerRejectsTakenUsernameAndEmail() {
        when(repository.findByUsername("alice")).thenReturn(Optional.of(existing()));
        assertThatThrownBy(() -> service.register(command("alice", "alice@example.com")))
                .isInstanceOf(DuplicateAccountException.class)
                .hasMessageContaining("用户名已被占用");

        when(repository.findByUsername("bob")).thenReturn(Optional.empty());
        when(repository.findByEmail("bob@example.com")).thenReturn(Optional.of(existing()));
        assertThatThrownBy(() -> service.register(command("bob", "bob@example.com")))
                .isInstanceOf(DuplicateAccountException.class)
                .hasMessageContaining("邮箱已被占用");
        verify(repository, never()).save(any());
    }

    @Test
    void updateProfileKeepsSameEmailButRejectsOthersEmail() {
        User user = existing();
        when(repository.findById("u1")).thenReturn(Optional.of(user));
        when(repository.findByEmail("alice@example.com")).thenReturn(Optional.of(user));

        User updated = service.updateProfile("u1", new UpdateUserProfileCommand("alice@example.com",
                PhoneNumber.ofChina("13900139000"), ADDRESS));

        assertThat(updated.phoneNumber().number()).isEqualTo("13900139000");
        verify(repository).save(user);
    }

    @Test
    void updateProfileRejectsEmailOfAnotherUser() {
        when(repository.findById("u1")).thenReturn(Optional.of(existing()));
        when(repository.findByEmail("taken@example.com"))
                .thenReturn(Optional.of(existing("u2", "taken@example.com")));

        assertThatThrownBy(() -> service.updateProfile("u1", new UpdateUserProfileCommand("taken@example.com",
                PhoneNumber.ofChina("13900139000"), ADDRESS)))
                .isInstanceOf(DuplicateAccountException.class)
                .hasMessageContaining("邮箱已被占用");
        verify(repository, never()).save(any());
    }

    @Test
    void disableAndEnableToggleTheFlag() {
        User user = existing();
        when(repository.findById("u1")).thenReturn(Optional.of(user));

        assertThat(service.setEnabled("u1", false).enabled()).isFalse();
        assertThat(service.setEnabled("u1", true).enabled()).isTrue();
    }

    @Test
    void requireThrows404ForUnknownId() {
        when(repository.findById("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.require("missing"))
                .isInstanceOf(UserNotFoundException.class)
                .hasMessageContaining("missing");
    }

    @Test
    void requireActiveOnlyPassesForEnabledAccounts() {
        User disabled = User.reconstruct("u1", "alice", "alice@example.com",
                PhoneNumber.ofChina("13800138000"), ADDRESS, false,
                Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-01-01T00:00:00Z"));
        when(repository.findById("u1")).thenReturn(Optional.of(disabled));
        assertThatThrownBy(() -> service.requireActive("u1"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("账号已禁用");

        when(repository.findById("u1")).thenReturn(Optional.of(existing()));
        assertThatCode(() -> service.requireActive("u1")).doesNotThrowAnyException();
    }

    @Test
    void concurrentRegisterOnUsernameIsMappedToConflict() {
        when(repository.findByUsername("alice")).thenReturn(Optional.empty());
        when(repository.findByEmail("alice@example.com")).thenReturn(Optional.empty());
        // 两个请求都查到"不存在"，唯一索引只放一个过
        doThrow(new DuplicateKeyException("Duplicate entry 'alice' for key 't_user.username'"))
                .when(repository).save(any(User.class));

        assertThatThrownBy(() -> service.register(command("alice", "alice@example.com")))
                .isInstanceOf(DuplicateAccountException.class)
                .hasMessageContaining("用户名");
    }

    @Test
    void concurrentRegisterOnEmailIsMappedToConflict() {
        when(repository.findByUsername("bob")).thenReturn(Optional.empty());
        when(repository.findByEmail("bob@example.com")).thenReturn(Optional.empty());
        doThrow(new DuplicateKeyException("Duplicate entry 'bob@example.com' for key 't_user.email'"))
                .when(repository).save(any(User.class));

        assertThatThrownBy(() -> service.register(command("bob", "bob@example.com")))
                .isInstanceOf(DuplicateAccountException.class)
                .hasMessageContaining("邮箱");
    }

    @Test
    void concurrentProfileEmailChangeIsMappedToConflict() {
        when(repository.findById("u1")).thenReturn(Optional.of(existing()));
        when(repository.findByEmail("new@example.com")).thenReturn(Optional.empty());
        // 查的时候还没人占用，写的瞬间被别人抢走
        doThrow(new DuplicateKeyException("Duplicate entry 'new@example.com' for key 't_user.email'"))
                .when(repository).save(any(User.class));

        assertThatThrownBy(() -> service.updateProfile("u1",
                new UpdateUserProfileCommand("new@example.com", PhoneNumber.ofChina("13800138000"), ADDRESS)))
                .isInstanceOf(DuplicateAccountException.class)
                .hasMessageContaining("邮箱");
    }

    private static RegisterUserCommand command(String username, String email) {
        return new RegisterUserCommand(username, email, PhoneNumber.ofChina("13800138000"), ADDRESS);
    }

    private static User existing() {
        return existing("u1", "alice@example.com");
    }

    private static User existing(String id, String email) {
        return User.reconstruct(id, "alice", email, PhoneNumber.ofChina("13800138000"), ADDRESS, true,
                Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-01-01T00:00:00Z"));
    }
}