package org.asura.security.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import org.asura.security.service.AccountService;
import org.asura.security.service.AccountSnapshot;
import org.asura.security.service.AccountSummary;
import org.asura.security.web.dto.UserView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 查询端点的委托与映射。
 *
 * <p>{@code @PreAuthorize} 的"自己 vs ADMIN"判定依赖方法级代理，纯单测里不会生效，
 * 由 {@code AuthorizationIT} 验证；这里补的是控制器自身的逻辑分支（如空列表、字段映射）。</p>
 */
class UserControllerTest {

    private final AccountService accountService = mock(AccountService.class);
    private final UserController controller = new UserController(accountService);

    @Test
    @DisplayName("查单个账号：快照原样映射成 UserView，不含密码")
    void getMapsSnapshot() {
        when(accountService.requireSnapshot("alice"))
                .thenReturn(new AccountSnapshot("alice", "a@example.com", "爱丽丝", true, List.of("ROLE_USER")));

        UserView view = controller.get("alice");

        assertThat(view.username()).isEqualTo("alice");
        assertThat(view.email()).isEqualTo("a@example.com");
        assertThat(view.fullName()).isEqualTo("爱丽丝");
        assertThat(view.roles()).containsExactly("ROLE_USER");
    }

    @Test
    @DisplayName("查列表：空表返回空列表，不是 null")
    void listReturnsEmptyList() {
        when(accountService.listAll()).thenReturn(List.of());

        assertThat(controller.list()).isEmpty();
    }

    @Test
    @DisplayName("查列表：有数据时原样返回（返回 Collections.emptyList 的实现能骗过空表用例）")
    void listReturnsAllRows() {
        when(accountService.listAll()).thenReturn(List.of(
                new AccountSummary("alice", "a@example.com", true),
                new AccountSummary("bob", "b@example.com", false)));

        assertThat(controller.list()).extracting(AccountSummary::username).containsExactly("alice", "bob");
    }
}