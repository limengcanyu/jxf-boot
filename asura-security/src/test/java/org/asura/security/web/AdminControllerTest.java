package org.asura.security.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import org.asura.security.service.AccountService;
import org.asura.security.service.AccountSnapshot;
import org.asura.security.web.dto.SetEnabledRequest;
import org.asura.security.web.dto.UserView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 管理端启停账号：返回回读后的状态，避免"回显请求值"造成的前端误导。
 */
class AdminControllerTest {

    private final AccountService accountService = mock(AccountService.class);
    private final AdminController controller = new AdminController(accountService);

    @Test
    @DisplayName("禁用：返回的是库里回读的 enabled=false")
    void disableReturnsPersistedState() {
        when(accountService.setEnabled("alice", false))
                .thenReturn(new AccountSnapshot("alice", "a@example.com", "爱丽丝", false, List.of("ROLE_USER")));

        UserView view = controller.setEnabled("alice", new SetEnabledRequest(false));

        assertThat(view.enabled()).isFalse();
        assertThat(view.username()).isEqualTo("alice");
    }

    @Test
    @DisplayName("启用：同理回读 true")
    void enableReturnsPersistedState() {
        when(accountService.setEnabled("alice", true))
                .thenReturn(new AccountSnapshot("alice", "a@example.com", "爱丽丝", true, List.of("ROLE_USER")));

        assertThat(controller.setEnabled("alice", new SetEnabledRequest(true)).enabled()).isTrue();
    }
}