package org.asura.security.service;

import org.asura.security.persist.UserAccount;
import org.asura.security.persist.UserAccountMapper;
import org.asura.security.security.UserPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/**
 * 登录时加载账号。
 * <p>
 * 关键点：这里必须把**角色一起查出来**。只返回用户不返回角色，
 * 认证会成功，但 {@code Authentication} 的权限集是空的——所有 {@code hasRole} 判断都失败，
 * 表现为"登录成功但每个接口 403"，而且日志里没有任何异常。
 */
@Service
public class AccountDetailsService implements UserDetailsService {

    private final UserAccountMapper mapper;

    public AccountDetailsService(UserAccountMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        UserAccount account = mapper.findByUsername(username);
        if (account == null) {
            // DaoAuthenticationProvider 默认会把它折叠成 BadCredentials，
            // 所以这里写"不存在"不会泄漏给客户端
            throw new UsernameNotFoundException("用户名不存在");
        }
        return new UserPrincipal(account.getId(), account.getUsername(), account.getPassword(),
                mapper.findRoleNames(account.getId()), account.isEnabled());
    }
}