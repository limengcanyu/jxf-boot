package org.asura.security.security;

import org.springframework.security.core.AuthenticatedPrincipal;

import java.util.List;

/**
 * 通过令牌认证时的主体：只保留断言里有的东西（用户名 + 角色），没有任何密码材料。
 * <p>
 * 与 {@link UserPrincipal} 分开是有意的——令牌认证路径不查库，拿不到邮箱、密码哈希这些字段，
 * 用同一个类型就得塞 null，反而给"令牌路径也能拿到密码"留了后门。
 * <p>
 * 必须实现 {@link AuthenticatedPrincipal}：{@code AbstractAuthenticationToken.getName()} 的取值顺序是
 * UserDetails → AuthenticatedPrincipal → Principal → {@code principal.toString()}。
 * 前三种都沾不上时，{@code authentication.name} 会变成整个 toString 的内容，
 * 于是 {@code #username == authentication.name} 永远为 false——接口静默 403，日志里什么都没有。
 */
public record AuthenticatedUser(String username, List<String> roles) implements AuthenticatedPrincipal {

    @Override
    public String getName() {
        return username;
    }
}