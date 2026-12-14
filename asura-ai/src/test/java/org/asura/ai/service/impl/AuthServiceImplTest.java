package org.asura.ai.service.impl;

import org.asura.ai.entity.Role;
import org.asura.ai.entity.User;
import org.asura.ai.mapper.UserMapper;
import org.asura.ai.security.JwtTokenProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 认证服务的分支行为，不启 Spring、不连库。
 *
 * <p>密码用真的 {@link BCryptPasswordEncoder}：编码器配错（比如注册时用
 * {@code encode}、登录时又拿明文比）是这类代码最常见的问题，mock 掉就测不出来了。
 * 其余两个协作者（mapper、tokenProvider）都是 mock。
 */
class AuthServiceImplTest {

    private final UserMapper userMapper = mock(UserMapper.class);
    private final JwtTokenProvider tokenProvider = mock(JwtTokenProvider.class);
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);
    private final AuthServiceImpl service = new AuthServiceImpl();

    AuthServiceImplTest() {
        ReflectionTestUtils.setField(service, "userMapper", userMapper);
        ReflectionTestUtils.setField(service, "passwordEncoder", passwordEncoder);
        ReflectionTestUtils.setField(service, "tokenProvider", tokenProvider);
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private static User existingUser() {
        User user = new User();
        user.setId("user-1");
        user.setUsername("rock");
        user.setEmail("rock@example.com");
        user.setRole(Role.USER);
        return user;
    }

    // ---------------------------------------------------------------- 登录

    @Test
    @DisplayName("登录成功：返回令牌，且响应里的用户信息不含密码哈希")
    void loginReturnsTokenWithoutPasswordHash() {
        User stored = existingUser();
        stored.setPassword(passwordEncoder.encode("s3cret"));
        when(userMapper.selectByUsername("rock")).thenReturn(stored);
        when(tokenProvider.generateToken("user-1", "rock", "USER")).thenReturn("jwt-token");

        Map<String, Object> result = service.login("rock", "s3cret");

        assertThat(result).containsEntry("token", "jwt-token");
        @SuppressWarnings("unchecked")
        Map<String, Object> user = (Map<String, Object>) result.get("user");
        assertThat(user).containsEntry("username", "rock");
        assertThat(user)
                .as("响应体里出现 password 字段就是把哈希发给了前端")
                .doesNotContainKey("password");
    }

    @Test
    @DisplayName("用户名不存在与密码错误必须能被区分")
    void loginSeparatesUnknownUserFromWrongPassword() {
        when(userMapper.selectByUsername("ghost")).thenReturn(null);
        assertThatThrownBy(() -> service.login("ghost", "x"))
                .hasMessageContaining("用户名不存在");

        User stored = existingUser();
        stored.setPassword(passwordEncoder.encode("right"));
        when(userMapper.selectByUsername("rock")).thenReturn(stored);
        assertThatThrownBy(() -> service.login("rock", "wrong"))
                .hasMessageContaining("密码错误");

        verify(tokenProvider, never()).generateToken(any(), any(), any());
    }

    // ---------------------------------------------------------------- 注册

    @Test
    @DisplayName("注册时密码落库前必须已被编码，角色缺省为 USER")
    void registerHashesPasswordAndDefaultsRole() {
        User input = new User();
        input.setUsername("newbie");
        input.setEmail("new@example.com");
        input.setPassword("plain-text");

        service.register(input);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).insert(captor.capture());
        User saved = captor.getValue();
        assertThat(saved.getPassword())
                .as("存明文密码是这类代码最严重的一类缺陷")
                .isNotEqualTo("plain-text")
                .startsWith("$2");
        assertThat(passwordEncoder.matches("plain-text", saved.getPassword())).isTrue();
        assertThat(saved.getRole()).isEqualTo(Role.USER);
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedAt()).isNotNull();
    }

    @Test
    @DisplayName("注册的三项必填校验各自拦得住")
    void registerRejectsMissingFields() {
        assertThatThrownBy(() -> service.register(userWith(null, "pw", "a@b.c")))
                .hasMessageContaining("用户名不能为空");
        assertThatThrownBy(() -> service.register(userWith("u", "", "a@b.c")))
                .hasMessageContaining("密码不能为空");
        assertThatThrownBy(() -> service.register(userWith("u", "pw", null)))
                .hasMessageContaining("邮箱不能为空");
        verify(userMapper, never()).insert(any(User.class));
    }

    @Test
    @DisplayName("用户名或邮箱重复时不允许落库")
    void registerRejectsDuplicates() {
        User taken = existingUser();
        when(userMapper.selectByUsername("rock")).thenReturn(taken);
        assertThatThrownBy(() -> service.register(userWith("rock", "pw123456", "other@example.com")))
                .hasMessageContaining("用户名已存在");

        when(userMapper.selectByUsername("fresh")).thenReturn(null);
        when(userMapper.selectByEmail("rock@example.com")).thenReturn(taken);
        assertThatThrownBy(() -> service.register(userWith("fresh", "pw123456", "rock@example.com")))
                .hasMessageContaining("邮箱已被注册");

        verify(userMapper, never()).insert(any(User.class));
    }

    @Test
    @DisplayName("注册允许 6 位以下的密码，改密却不允许——口径不一致")
    void registerDoesNotEnforceThePasswordRuleThatChangePasswordDoes() {
        // 这条不是在夸它：changePassword 要求长度 >= 6，register 没有这条校验。
        // 钉住现状，将来统一口径时这条会红，改它即可。
        service.register(userWith("shortpw", "1", "s@example.com"));
        verify(userMapper).insert(any(User.class));
    }

    // ---------------------------------------------------------------- 改密

    @Test
    @DisplayName("改密成功后保存的是新密码的哈希")
    void changePasswordStoresNewHash() {
        User stored = existingUser();
        stored.setPassword(passwordEncoder.encode("old-pass"));
        when(userMapper.selectByUsername("rock")).thenReturn(stored);
        authenticateAs("rock");

        assertThat(service.changePassword("old-pass", "new-pass-123")).isTrue();

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).updateById(captor.capture());
        assertThat(passwordEncoder.matches("new-pass-123", captor.getValue().getPassword())).isTrue();
    }

    @Test
    @DisplayName("旧密码错、新密码过短都会被拒，且不落库")
    void changePasswordRejectsBadInput() {
        User stored = existingUser();
        stored.setPassword(passwordEncoder.encode("old-pass"));
        when(userMapper.selectByUsername("rock")).thenReturn(stored);
        authenticateAs("rock");

        assertThatThrownBy(() -> service.changePassword("wrong", "new-pass-123"))
                .hasMessageContaining("旧密码不正确");
        assertThatThrownBy(() -> service.changePassword("old-pass", "12345"))
                .hasMessageContaining("新密码长度不能小于6位");
        verify(userMapper, never()).updateById(any(User.class));
    }

    // ---------------------------------------------------------------- 登出

    @Test
    @DisplayName("登出把 token 记入黑名单，重复登出不会炸")
    void logoutBlacklistsToken() {
        service.logout("Bearer token-abc");
        assertThat(AuthServiceImpl.isTokenInvalidated("token-abc"))
                .as("存进黑名单的必须是裸 token，带 Bearer 前缀会导致过滤器查不到")
                .isTrue();

        service.logout("token-abc");
        assertThat(AuthServiceImpl.isTokenInvalidated("token-abc")).isTrue();
        assertThat(AuthServiceImpl.isTokenInvalidated("other-token")).isFalse();
    }

    @Test
    @DisplayName("空 token 与 null 不写黑名单")
    void logoutIgnoresBlankToken() {
        service.logout(null);
        service.logout("");
        service.logout("Bearer ");
        assertThat(AuthServiceImpl.isTokenInvalidated("")).isFalse();
    }

    private static void authenticateAs(String username) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(username, null));
    }

    private static User userWith(String username, String password, String email) {
        User user = new User();
        user.setUsername(username);
        user.setPassword(password);
        user.setEmail(email);
        return user;
    }

    @Test
    @DisplayName("getCurrentUser：从 SecurityContext 取用户名再回表，不缓存")
    void getCurrentUserReadsFromSecurityContext() {
        authenticateAs("alice");
        User stored = userWith("alice", "hash", "alice@example.com");
        org.mockito.Mockito.when(userMapper.selectByUsername("alice")).thenReturn(stored);

        assertThat(service.getCurrentUser()).isSameAs(stored);
        org.mockito.Mockito.verify(userMapper).selectByUsername("alice");
    }
}
