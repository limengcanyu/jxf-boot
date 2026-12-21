package org.asura.security.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.asura.security.exception.SelfLockoutException;
import org.asura.security.security.AccountAccess;
import org.asura.security.service.AccountService;
import org.asura.security.service.AccountSnapshot;
import org.asura.security.web.dto.SetEnabledRequest;
import org.asura.security.web.dto.UserView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;

/**
 * 管理端启停账号：返回回读后的状态，避免"回显请求值"造成的前端误导。
 */
class AdminControllerTest {

    private final AccountService accountService = mock(AccountService.class);

    private final Authentication admin = authentication("admin");

    private final AdminController controller = new AdminController(accountService, new AccountAccess());

    @Test
    @DisplayName("禁用：返回的是库里回读的 enabled=false")
    void disableReturnsPersistedState() {
        when(accountService.setEnabled("alice", false))
                .thenReturn(new AccountSnapshot("alice", "a@example.com", "爱丽丝", false, List.of("ROLE_USER")));

        UserView view = controller.setEnabled("alice", new SetEnabledRequest(false), admin);

        assertThat(view.enabled()).isFalse();
        assertThat(view.username()).isEqualTo("alice");
    }

    @Test
    @DisplayName("启用：同理回读 true")
    void enableReturnsPersistedState() {
        when(accountService.setEnabled("alice", true))
                .thenReturn(new AccountSnapshot("alice", "a@example.com", "爱丽丝", true, List.of("ROLE_USER")));

        assertThat(controller.setEnabled("alice", new SetEnabledRequest(true), admin).enabled()).isTrue();
    }

    @Test
    @DisplayName("用户名换个大小写禁用自己 → 仍然 409（库里 ALICE 与 alice 是同一条记录）")
    void cannotDisableSelfInDifferentCase() {
        assertThatThrownBy(() -> controller.setEnabled("ADMIN", new SetEnabledRequest(false), admin))
                .isInstanceOf(SelfLockoutException.class)
                .hasMessageContaining("ADMIN");

        verify(accountService, never()).setEnabled("ADMIN", false);
    }

    @Test
    @DisplayName("禁用自己 → 409，且不会真的去改库")
    void cannotDisableSelf() {
        assertThatThrownBy(() -> controller.setEnabled("admin", new SetEnabledRequest(false), admin))
                .isInstanceOf(SelfLockoutException.class)
                .hasMessageContaining("admin");

        verify(accountService, never()).setEnabled("admin", false);
    }

    @Test
    @DisplayName("启用自己不受限制：本来就没登录状态可丢")
    void canEnableSelf() {
        when(accountService.setEnabled("admin", true))
                .thenReturn(new AccountSnapshot("admin", null, null, true, List.of("ROLE_ADMIN")));

        assertThat(controller.setEnabled("admin", new SetEnabledRequest(true), admin).enabled()).isTrue();
    }

    private static Authentication authentication(String username) {
        Authentication authentication = mock(Authentication.class);
        when(authentication.getName()).thenReturn(username);
        return authentication;
    }
}