package org.asura.security.security;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;

/**
 * 登录期间使用的认证主体：用户 + 密码哈希 + 权限。
 * <p>
 * 用 record 表达"不可变"，并且显式覆写 {@code toString()}——record 默认的 toString 会把
 * 每个组件都打出来，包括密码哈希。日志里出现一次哈希就等于泄露一份离线爆破素材。
 */
public record UserPrincipal(Long id, String username, String password, List<String> roles, boolean enabled)
        implements UserDetails {

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return roles.stream().map(SimpleGrantedAuthority::new).toList();
    }

    @Override
    public String getPassword() {
        return password;
    }

    @Override
    public String getUsername() {
        return username;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    @Override
    public String toString() {
        return "UserPrincipal[id=" + id + ", username=" + username + ", roles=" + roles + "]";
    }
}