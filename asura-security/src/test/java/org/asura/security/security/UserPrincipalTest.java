package org.asura.security.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 两个认证主体的边界行为。
 *
 * <p>{@code UserPrincipal.toString()} 是本类唯一真正的逻辑：record 默认实现会把密码哈希打出来，
 * 一旦有人删掉这段覆写，哈希就会随日志落到磁盘——所以用测试把它钉死。
 * {@code AuthenticatedUser.getName()} 则决定 {@code authentication.name}，删掉它 {@code @PreAuthorize} 会静默全失败。</p>
 */
class UserPrincipalTest {

    private static final String HASH = "$2a$10$abcdefghijklmnopqrstuv";

    @Test
    @DisplayName("toString 不含密码哈希")
    void toStringHidesPassword() {
        UserPrincipal principal = new UserPrincipal(1L, "alice", HASH, List.of("ROLE_USER"), true);

        assertThat(principal.toString())
                .contains("alice", "ROLE_USER")
                .doesNotContain(HASH)
                .doesNotContain("password");
    }

    @Test
    @DisplayName("角色原样成为权限；三个 non-expired/locked 标志恒为 true，enabled 跟随账号")
    void userDetailsContract() {
        UserPrincipal enabled = new UserPrincipal(1L, "alice", HASH, List.of("ROLE_ADMIN", "ROLE_USER"), true);
        UserPrincipal disabled = new UserPrincipal(2L, "bob", HASH, List.of(), false);

        assertThat(enabled.getAuthorities()).extracting(Object::toString)
                .containsExactly("ROLE_ADMIN", "ROLE_USER");
        assertThat(enabled.isAccountNonExpired()).isTrue();
        assertThat(enabled.isAccountNonLocked()).isTrue();
        assertThat(enabled.isCredentialsNonExpired()).isTrue();
        assertThat(enabled.isEnabled()).isTrue();
        assertThat(disabled.isEnabled()).isFalse();
        assertThat(disabled.getAuthorities()).isEmpty();
    }

    @Test
    @DisplayName("AuthenticatedUser.getName 返回用户名（令牌路径的 authentication.name 来源）")
    void authenticatedUserName() {
        AuthenticatedUser user = new AuthenticatedUser("alice", List.of("ROLE_USER"));

        assertThat(user.getName()).isEqualTo("alice");
        assertThat(user.username()).isEqualTo("alice");
    }
}