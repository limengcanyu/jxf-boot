package org.asura.security.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import org.asura.security.security.AuthenticatedUser;
import org.asura.security.security.IssuedToken;
import org.asura.security.security.JwtTokenService;
import org.asura.security.service.AccountService;
import org.asura.security.service.AccountSnapshot;
import org.asura.security.web.dto.LoginRequest;
import org.asura.security.web.dto.MeView;
import org.asura.security.web.dto.RegisterRequest;
import org.asura.security.web.dto.TokenView;
import org.asura.security.web.dto.UserView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/**
 * 三个端点的成功路径与"角色过滤"这一处容易出错的细节。
 *
 * <p>失败路径（密码错 → 401、禁用 → 403）在 {@code ApiExceptionHandlerTest} 与 {@code AuthIT}；
 * 这里只保证控制器不吞异常、不往令牌里塞非角色权限。</p>
 */
class AuthControllerTest {

    private final AuthenticationManager authenticationManager = mock(AuthenticationManager.class);
    private final JwtTokenService tokenService = mock(JwtTokenService.class);
    private final AccountService accountService = mock(AccountService.class);
    private final AuthController controller = new AuthController(authenticationManager, tokenService, accountService);

    private static Authentication authenticated(String name, String... authorities) {
        return UsernamePasswordAuthenticationToken.authenticated(name, null,
                java.util.Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList());
    }

    @Test
    @DisplayName("登录：只把 ROLE_ 开头的权限写进令牌，Spring Security 的 FACTOR_PASSWORD 必须被丢掉")
    void loginFiltersNonRoleAuthorities() {
        when(authenticationManager.authenticate(any())).thenReturn(
                authenticated("alice", "ROLE_USER", "ROLE_ADMIN", "FACTOR_PASSWORD"));
        Instant expiresAt = Instant.parse("2030-01-01T00:00:00Z");
        when(tokenService.issue("alice", List.of("ROLE_USER", "ROLE_ADMIN")))
                .thenReturn(new IssuedToken("jwt-value", expiresAt));

        TokenView view = controller.login(new LoginRequest("alice", "secret123"));

        assertThat(view.accessToken()).isEqualTo("jwt-value");
        assertThat(view.tokenType()).isEqualTo("Bearer");
        assertThat(view.expiresAt()).isEqualTo(expiresAt);
        assertThat(view.username()).isEqualTo("alice");
        assertThat(view.roles()).containsExactly("ROLE_USER", "ROLE_ADMIN");
    }

    @Test
    @DisplayName("登录：用请求里的明文用户名/密码去认证（不做任何预设处理）")
    void loginPassesCredentialsToManager() {
        when(authenticationManager.authenticate(any())).thenReturn(authenticated("alice", "ROLE_USER"));
        when(tokenService.issue(any(), any())).thenReturn(new IssuedToken("t", Instant.now()));

        controller.login(new LoginRequest("alice", "secret123"));

        verify(authenticationManager).authenticate(org.mockito.ArgumentMatchers.argThat(token ->
                token instanceof UsernamePasswordAuthenticationToken up
                        && "alice".equals(up.getPrincipal())
                        && "secret123".equals(up.getCredentials())));
    }

    @Test
    @DisplayName("登录：认证异常原样抛出，交给 ApiExceptionHandler（控制器不自己拼 401）")
    void loginPropagatesAuthenticationFailure() {
        when(authenticationManager.authenticate(any())).thenThrow(new BadCredentialsException("bad"));

        assertThatThrownBy(() -> controller.login(new LoginRequest("alice", "wrong")))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test
    @DisplayName("注册：返回 UserView，且没有密码字段")
    void registerReturnsView() {
        when(accountService.register("alice", "secret123", "a@example.com", "爱丽丝"))
                .thenReturn(new AccountSnapshot("alice", "a@example.com", "爱丽丝", true, List.of("ROLE_USER")));

        UserView view = controller.register(new RegisterRequest("alice", "secret123", "a@example.com", "爱丽丝"));

        assertThat(view).isEqualTo(new UserView("alice", "a@example.com", "爱丽丝", true, List.of("ROLE_USER")));
    }

    @Test
    @DisplayName("/me：令牌路径 → 用 AuthenticatedUser 里的角色")
    void meFromTokenPrincipal() {
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                new AuthenticatedUser("alice", List.of("ROLE_USER")), null,
                List.of(new SimpleGrantedAuthority("ROLE_USER")));

        MeView view = controller.me(authentication);

        assertThat(view.username()).isEqualTo("alice");
        assertThat(view.roles()).containsExactly("ROLE_USER");
    }

    @Test
    @DisplayName("/me：其它认证方式（如会话/测试上下文）→ 只给用户名，角色为空而不是猜")
    void meFromForeignPrincipal() {
        // 用户名密码路径的 principal 是 UserDetails，不是 AuthenticatedUser
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                new org.asura.security.security.UserPrincipal(2L, "bob", "$2a$10$hash",
                        List.of("ROLE_ADMIN"), true), null, List.of());

        MeView view = controller.me(authentication);

        assertThat(view.username()).isEqualTo("bob");
        assertThat(view.roles()).isEmpty();
    }
}