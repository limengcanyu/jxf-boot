package org.asura.security.web;

import jakarta.validation.Valid;
import org.asura.security.security.AuthenticatedUser;
import org.asura.security.security.IssuedToken;
import org.asura.security.security.JwtTokenService;
import org.asura.security.security.UserPrincipal;
import org.asura.security.service.AccountService;
import org.asura.security.service.AccountSnapshot;
import org.asura.security.web.dto.LoginRequest;
import org.asura.security.web.dto.MeView;
import org.asura.security.web.dto.RegisterRequest;
import org.asura.security.web.dto.TokenView;
import org.asura.security.web.dto.UserView;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 登录 / 注册 / 当前身份。
 * <p>
 * 认证失败不在这里 catch：{@code BadCredentialsException}、{@code DisabledException}
 * 交给 {@code ApiExceptionHandler} 统一翻译成 401 / 403，控制器只关心成功路径。
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final JwtTokenService tokenService;
    private final AccountService accountService;

    public AuthController(AuthenticationManager authenticationManager,
                          JwtTokenService tokenService,
                          AccountService accountService) {
        this.authenticationManager = authenticationManager;
        this.tokenService = tokenService;
        this.accountService = accountService;
    }

    @PostMapping("/login")
    public TokenView login(@Valid @RequestBody LoginRequest request) {
        Authentication authentication = authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(request.username(), request.password()));

        // 只取 ROLE_ 前缀的权限。Spring Security 7 会在认证成功后追加一个
        // FactorGrantedAuthority（FACTOR_PASSWORD）表示"本会话使用密码因子认证"，
        // 直接 stream 全部 authorities 会把它当成角色写进令牌，前端拿到的角色列表就多出一项。
        List<String> roles = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(authority -> authority.startsWith("ROLE_"))
                .toList();

        IssuedToken token = tokenService.issue(authentication.getName(), roles);
        return new TokenView(token.value(), "Bearer", token.expiresAt(), authentication.getName(), roles);
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public UserView register(@Valid @RequestBody RegisterRequest request) {
        AccountSnapshot created = accountService.register(
                request.username(), request.password(), request.email(), request.fullName());
        return UserView.from(created);
    }

    /**
     * 当前身份。令牌认证路径下 principal 是 {@link AuthenticatedUser}，
     * 用 {@link UserPrincipal} 强转会 ClassCastException——两条认证路径的类型不同是刻意的。
     */
    @GetMapping("/me")
    public MeView me(Authentication authentication) {
        if (authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return new MeView(user.username(), user.roles());
        }
        return new MeView(authentication.getName(), List.of());
    }
}