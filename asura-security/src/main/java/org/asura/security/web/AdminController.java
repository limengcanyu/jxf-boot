package org.asura.security.web;

import jakarta.validation.Valid;
import org.asura.security.service.AccountService;
import org.asura.security.web.dto.SetEnabledRequest;
import org.asura.security.web.dto.UserView;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端。
 * <p>
 * 整条路径由 filter chain 的 {@code /api/admin/** → hasRole("ADMIN")} 保护，
 * 方法上不再写 {@code @PreAuthorize}——同一件事在两处声明，改的时候必然漏一处。
 */
@RestController
@RequestMapping("/api/admin/users")
public class AdminController {

    private final AccountService accountService;

    public AdminController(AccountService accountService) {
        this.accountService = accountService;
    }

    /**
     * 禁用后：已签发的令牌在过期前仍然有效（无状态令牌的固有代价），
     * 但重新登录会被 {@code DisabledException} 拦下。要"立即踢下线"必须引入撤销列表或每次查库。
     */
    @PutMapping("/{username}/enabled")
    public UserView setEnabled(@PathVariable String username, @Valid @RequestBody SetEnabledRequest request) {
        return UserView.from(accountService.setEnabled(username, request.enabled()));
    }
}