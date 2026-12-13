package org.asura.security.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import org.asura.security.persist.UserAccount;
import org.asura.security.persist.UserAccountMapper;
import org.asura.security.security.UserPrincipal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

/**
 * 登录装载：角色必须跟着一起查。
 *
 * <p>只返回用户不返回角色，认证会成功但权限集为空——所有 {@code hasRole} 都失败，
 * 表现为"登录成功、每个接口 403"，日志里没有任何异常。这条是本类唯一的存在理由。</p>
 */
class AccountDetailsServiceTest {

    private final UserAccountMapper mapper = mock(UserAccountMapper.class);
    private final AccountDetailsService service = new AccountDetailsService(mapper);

    private static UserAccount account(boolean enabled) {
        UserAccount account = new UserAccount();
        account.setId(5L);
        account.setUsername("alice");
        account.setPassword("$2a$10$hash");
        account.setEnabled(enabled);
        return account;
    }

    @Test
    @DisplayName("用户不存在 → UsernameNotFoundException（由 DaoAuthenticationProvider 折叠成 BadCredentials）")
    void missingUser() {
        when(mapper.findByUsername("ghost")).thenReturn(null);

        assertThatThrownBy(() -> service.loadUserByUsername("ghost"))
                .isInstanceOf(UsernameNotFoundException.class)
                .hasMessageContaining("用户名不存在");
    }

    @Test
    @DisplayName("返回的 UserDetails 带角色、带 enabled、带密码哈希（校验时需要）")
    void loadsRolesAndFlags() {
        when(mapper.findByUsername("alice")).thenReturn(account(true));
        when(mapper.findRoleNames(5L)).thenReturn(List.of("ROLE_ADMIN"));

        UserDetails user = service.loadUserByUsername("alice");

        assertThat(user).isInstanceOf(UserPrincipal.class);
        assertThat(user.getUsername()).isEqualTo("alice");
        assertThat(user.getPassword()).isEqualTo("$2a$10$hash");
        assertThat(user.isEnabled()).isTrue();
        assertThat(user.getAuthorities()).extracting(Object::toString).containsExactly("ROLE_ADMIN");
    }

    @Test
    @DisplayName("禁用账号：enabled=false 会交给 DaoAuthenticationProvider 抛 DisabledException")
    void disabledAccountKeepsFlag() {
        when(mapper.findByUsername("bob")).thenReturn(account(false));
        when(mapper.findRoleNames(5L)).thenReturn(List.of("ROLE_USER"));

        assertThat(service.loadUserByUsername("bob").isEnabled()).isFalse();
    }
}