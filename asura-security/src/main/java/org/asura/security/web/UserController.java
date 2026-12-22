package org.asura.security.web;

import org.asura.security.service.AccountService;
import org.asura.security.service.AccountSnapshot;
import org.asura.security.service.AccountSummary;
import org.asura.security.web.dto.UserView;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 账号查询。
 * <p>
 * 这里用方法级鉴权演示"行级"授权：URL 规则只能表达"这个路径要 ADMIN"，
 * 表达不了"只能看自己那条记录"。
 */
@RestController
@RequestMapping("/api/users")
public class UserController {

    private final AccountService accountService;

    public UserController(AccountService accountService) {
        this.accountService = accountService;
    }

    /**
     * 自己可以看自己，ADMIN 可以看任何人。
     * <p>
     * {@code authentication.name} 来自令牌里的 sub，不是请求参数，无法伪造。
     * <p>
     * 比较走 {@code @accountAccess.isSelf} 而不是 {@code #username == authentication.name}：
     * 库里的对比是大小写不敏感的，SpEL 的 {@code ==} 不是——实测 {@code GET /api/users/Alice}
     * 拿 alice 自己的令牌会 403。
     */
    @GetMapping("/{username}")
    @PreAuthorize("@accountAccess.isSelf(#username, authentication.name) or hasRole('ADMIN')")
    public UserView get(@PathVariable String username) {
        return UserView.from(accountService.requireSnapshot(username));
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public List<AccountSummary> list() {
        return accountService.listAll();
    }
}