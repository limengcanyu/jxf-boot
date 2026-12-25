package org.asura.security.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.asura.security.exception.AccountNotFoundException;
import org.asura.security.exception.DuplicateUsernameException;
import org.asura.security.persist.UserAccount;
import org.asura.security.persist.UserAccountMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 账号注册与启停的<b>业务守卫</b>。
 *
 * <p>真库行为（唯一索引、事务回滚）由 {@code AuthIT} 在 H2 上验证；这里只钉住
 * "什么时候拒绝、拒绝前有没有写库"——这两件事不该依赖数据库才能测。</p>
 */
class AccountServiceTest {

    private final UserAccountMapper mapper = mock(UserAccountMapper.class);
    private final PasswordEncoder encoder = new BCryptPasswordEncoder();
    private final AccountService service = new AccountService(mapper, encoder);

    private static UserAccount account(Long id, String username, boolean enabled) {
        UserAccount account = new UserAccount();
        account.setId(id);
        account.setUsername(username);
        account.setEmail(username + "@example.com");
        account.setFullName("姓名");
        account.setEnabled(enabled);
        account.setPassword("$2a$10$hash");
        return account;
    }

    @Test
    @DisplayName("并发注册同名：唯一键冲突翻译成 409，而不是 500")
    void concurrentDuplicateInsertIsMappedToConflict() {
        when(mapper.countByUsername("alice")).thenReturn(0);
        // 两个请求都查到 0，随后唯一索引只放一个过
        when(mapper.insert(any(UserAccount.class))).thenThrow(new DuplicateKeyException("uk_users_username"));

        assertThatThrownBy(() -> service.register("alice", "secret", null, null))
                .isInstanceOf(DuplicateUsernameException.class)
                .hasMessageContaining("alice");
    }

    @Test
    @DisplayName("注册：密码落库前必须被 BCrypt 编码，且默认角色是 ROLE_USER")
    void registerEncodesPasswordAndGrantsDefaultRole() {
        when(mapper.countByUsername("alice")).thenReturn(0);
        when(mapper.insert(any(UserAccount.class))).thenAnswer(inv -> {
            UserAccount saved = inv.getArgument(0);
            saved.setId(7L);
            return 1;
        });
        when(mapper.insertRoleByName(7L, AccountService.DEFAULT_ROLE)).thenReturn(1);

        AccountSnapshot snapshot = service.register("alice", "secret123", "a@example.com", "爱丽丝");

        assertThat(snapshot.username()).isEqualTo("alice");
        // setEmail/setFullName 漏掉时 username 与角色照样对，只有资料字段是 null——注册接口会"成功"但资料丢一半
        assertThat(snapshot.email()).isEqualTo("a@example.com");
        assertThat(snapshot.fullName()).isEqualTo("爱丽丝");
        assertThat(snapshot.enabled()).isTrue();
        assertThat(snapshot.roles()).containsExactly("ROLE_USER");
    }

    @Test
    @DisplayName("注册：写进 mapper 的密码是哈希，不是明文（这条最容易被改回去）")
    void registerNeverStoresRawPassword() {
        when(mapper.countByUsername(any())).thenReturn(0);
        AtomicReference<UserAccount> saved = new AtomicReference<>();
        when(mapper.insert(any(UserAccount.class))).thenAnswer(inv -> {
            UserAccount account = inv.getArgument(0);
            account.setId(1L);
            saved.set(account);
            return 1;
        });
        when(mapper.insertRoleByName(anyLong(), any())).thenReturn(1);

        service.register("alice", "secret123", null, null);

        assertThat(saved.get().getPassword()).isNotEqualTo("secret123");
        assertThat(encoder.matches("secret123", saved.get().getPassword())).isTrue();
    }

    @Test
    @DisplayName("注册：用户名已存在时不写库、不授角色")
    void registerRejectsDuplicate() {
        when(mapper.countByUsername("alice")).thenReturn(1);

        assertThatThrownBy(() -> service.register("alice", "secret123", null, null))
                .isInstanceOf(DuplicateUsernameException.class)
                .hasMessageContaining("alice");

        verify(mapper, never()).insert(any(UserAccount.class));
        verify(mapper, never()).insertRoleByName(anyLong(), any());
    }

    @Test
    @DisplayName("注册：角色行没写进去 → 直接失败，不留一个“能登录但处处 403”的账号")
    void registerFailsWhenRoleSeedMissing() {
        when(mapper.countByUsername("alice")).thenReturn(0);
        when(mapper.insert(any(UserAccount.class))).thenAnswer(inv -> {
            ((UserAccount) inv.getArgument(0)).setId(9L);
            return 1;
        });
        // 角色表没初始化，INSERT ... SELECT 影响 0 行
        when(mapper.insertRoleByName(9L, AccountService.DEFAULT_ROLE)).thenReturn(0);

        assertThatThrownBy(() -> service.register("alice", "secret123", null, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("data.sql");
    }

    @Test
    @DisplayName("requireSnapshot：查不到 → 404 语义")
    void requireSnapshotMissing() {
        when(mapper.findByUsername("ghost")).thenReturn(null);

        assertThatThrownBy(() -> service.requireSnapshot("ghost"))
                .isInstanceOf(AccountNotFoundException.class);
    }

    @Test
    @DisplayName("requireSnapshot：角色来自独立查询（不是账号表上的字段）")
    void requireSnapshotLoadsRoles() {
        when(mapper.findByUsername("alice")).thenReturn(account(3L, "alice", true));
        when(mapper.findRoleNames(3L)).thenReturn(List.of("ROLE_ADMIN", "ROLE_USER"));

        AccountSnapshot snapshot = service.requireSnapshot("alice");

        assertThat(snapshot.roles()).containsExactly("ROLE_ADMIN", "ROLE_USER");
        assertThat(snapshot.enabled()).isTrue();
    }

    @Test
    @DisplayName("listAll：摘要不带角色、不带密码")
    void listAllMapsToSummary() {
        when(mapper.findAll()).thenReturn(List.of(account(1L, "alice", true), account(2L, "bob", false)));

        List<AccountSummary> list = service.listAll();

        assertThat(list).extracting(AccountSummary::username).containsExactly("alice", "bob");
        assertThat(list).extracting(AccountSummary::enabled).containsExactly(true, false);
    }

    @Test
    @DisplayName("setEnabled：账号不存在 → 404，且不会去发 UPDATE")
    void setEnabledMissing() {
        when(mapper.findByUsername("ghost")).thenReturn(null);

        assertThatThrownBy(() -> service.setEnabled("ghost", false))
                .isInstanceOf(AccountNotFoundException.class);

        verify(mapper, never()).updateEnabled(any(), anyBoolean());
    }

    @Test
    @DisplayName("setEnabled：重复设置同一状态（UPDATE 影响 0 行）仍然成功，不报 404")
    void setEnabledSameStateIsNotMissing() {
        // 连接串一旦打开 useAffectedRows=true，把已启用的账号再设一次 enabled=true 会返回 0 行；
        // 用 UPDATE 的返回值判断存在性就会把"用户存在"误报成 404
        when(mapper.findByUsername("alice")).thenReturn(account(1L, "alice", true));
        when(mapper.updateEnabled("alice", true)).thenReturn(0);
        when(mapper.findRoleNames(1L)).thenReturn(List.of("ROLE_USER"));

        AccountSnapshot snapshot = service.setEnabled("alice", true);

        assertThat(snapshot.enabled()).isTrue();
        verify(mapper).updateEnabled("alice", true);
    }

    @Test
    @DisplayName("setEnabled：成功时回读，返回的是库里真实状态")
    void setEnabledReturnsPersistedState() {
        when(mapper.updateEnabled("alice", false)).thenReturn(1);
        when(mapper.findByUsername("alice")).thenReturn(account(1L, "alice", false));
        when(mapper.findRoleNames(1L)).thenReturn(List.of("ROLE_USER"));

        AccountSnapshot snapshot = service.setEnabled("alice", false);

        assertThat(snapshot.enabled()).isFalse();
        verify(mapper).updateEnabled(eq("alice"), eq(false));
    }
}