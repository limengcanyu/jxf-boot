package org.asura.modulith.structure.user;

import org.asura.modulith.structure.shared.exception.DuplicateUsernameException;
import org.asura.modulith.structure.shared.exception.UserNotFoundException;
import org.asura.modulith.structure.user.dto.RegisterUserRequest;
import org.asura.modulith.structure.user.dto.UserView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 用户业务规则。
 *
 * <p>两条容易漏的：用户名唯一性必须在插入前查（否则等数据库唯一键报错，错误文案没法控制）；
 * 显示名留空要回落到用户名，而不是存一个空串。
 */
class UserServiceTest {

    private final UserRepository repository = mock(UserRepository.class);
    private final UserService service = new UserService(repository);

    @Test
    @DisplayName("重名直接拒，不再落库")
    void rejectsDuplicateUsername() {
        when(repository.countByUsername("alice")).thenReturn(1);

        assertThatThrownBy(() -> service.register(new RegisterUserRequest("alice", "Alice")))
                .isInstanceOf(DuplicateUsernameException.class)
                .hasMessageContaining("alice");
        verify(repository, never()).insert(anyString(), anyString());
    }

    @Test
    @DisplayName("并发注册同名：唯一键冲突翻译成 409，而不是 500")
    void concurrentDuplicateInsertIsMappedToConflict() {
        when(repository.countByUsername("alice")).thenReturn(0);
        // 两个请求都查到 0，随后数据库唯一键只放一个过——这时 insert 抛的是 DuplicateKeyException
        when(repository.insert("alice", "alice")).thenThrow(new DuplicateKeyException("uk_username"));

        assertThatThrownBy(() -> service.register(new RegisterUserRequest("alice", null)))
                .isInstanceOf(DuplicateUsernameException.class)
                .hasMessageContaining("alice");
    }

    @Test
    @DisplayName("显示名留空回落到用户名，回查后返回视图")
    void fallsBackToUsernameAsDisplayName() {
        when(repository.countByUsername("bob")).thenReturn(0);
        when(repository.insert("bob", "bob")).thenReturn(7L);
        when(repository.findById(7L)).thenReturn(Optional.of(new UserAccount(7L, "bob", "bob")));

        UserView view = service.register(new RegisterUserRequest("bob", "   "));

        assertThat(view.id()).isEqualTo(7L);
        assertThat(view.displayName()).isEqualTo("bob");
        verify(repository).insert("bob", "bob");
    }

    @Test
    @DisplayName("显示名有值就按传入的存")
    void keepsGivenDisplayName() {
        when(repository.countByUsername("carol")).thenReturn(0);
        when(repository.insert("carol", "Carol Chen")).thenReturn(8L);
        when(repository.findById(8L)).thenReturn(Optional.of(new UserAccount(8L, "carol", "Carol Chen")));

        assertThat(service.register(new RegisterUserRequest("carol", "Carol Chen")).displayName())
                .isEqualTo("Carol Chen");
    }

    @Test
    @DisplayName("显示名两端空格要裁掉，不能带着空格入库")
    void trimsGivenDisplayName() {
        when(repository.countByUsername("erin")).thenReturn(0);
        when(repository.insert("erin", "Erin Li")).thenReturn(10L);
        when(repository.findById(10L)).thenReturn(Optional.of(new UserAccount(10L, "erin", "Erin Li")));

        assertThat(service.register(new RegisterUserRequest("erin", "  Erin Li  ")).displayName())
                .isEqualTo("Erin Li");
    }

    @Test
    @DisplayName("插入后立刻查不到是数据层异常，必须显式报错而不是返回 null")
    void insertThenMissingIsStateError() {
        when(repository.countByUsername("dave")).thenReturn(0);
        when(repository.insert("dave", "dave")).thenReturn(9L);
        when(repository.findById(9L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.register(new RegisterUserRequest("dave", null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("查不到");
    }

    @Test
    @DisplayName("按 id 查不到抛 UserNotFoundException")
    void requireMissing() {
        when(repository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.require(99L))
                .isInstanceOf(UserNotFoundException.class);
    }

    @Test
    @DisplayName("跨模块的存在性校验：在就静默通过，不在就抛")
    void requireExists() {
        when(repository.existsById(1L)).thenReturn(true);
        service.requireExists(1L);

        when(repository.existsById(2L)).thenReturn(false);
        assertThatThrownBy(() -> service.requireExists(2L))
                .isInstanceOf(UserNotFoundException.class);
    }
}