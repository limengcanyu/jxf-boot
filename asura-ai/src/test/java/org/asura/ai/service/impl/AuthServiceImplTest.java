package org.asura.ai.service.impl;

import org.asura.ai.entity.Role;
import org.asura.ai.entity.User;
import org.asura.ai.exception.ConflictException;
import org.asura.ai.mapper.UserMapper;
import org.asura.ai.security.JwtTokenProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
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
        // 空串与 null 走的是同一个 if 的两个半边，只测 null 等于只测了一半：
        // 前端把输入框清空后传的是 ""，不是 null
        assertThatThrownBy(() -> service.register(userWith("", "pw", "a@b.c")))
                .hasMessageContaining("用户名不能为空");
        assertThatThrownBy(() -> service.register(userWith("u", null, "a@b.c")))
                .hasMessageContaining("密码不能为空");
        assertThatThrownBy(() -> service.register(userWith("u", "pw", "")))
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
    @DisplayName("注册时请求体里的 role 一律被忽略，只能成为普通用户")
    void registerIgnoresRoleFromRequestBody() {
        User input = userWith("sneaky", "pw123456", "sneaky@example.com");
        // 这就是攻击者的请求体：{"username":"sneaky",...,"role":"ADMIN"}
        input.setRole(Role.ADMIN);

        service.register(input);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).insert(captor.capture());
        assertThat(captor.getValue().getRole())
                .as("从注册接口读 role，等于让任何人都能把\"管理员\"三个字写进请求体")
                .isEqualTo(Role.USER);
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
    @DisplayName("改密要刷新 updatedAt：漏掉它「最后修改时间」永远停在注册那一刻")
    void changePasswordStampsUpdatedAt() {
        User stored = existingUser();
        stored.setPassword(passwordEncoder.encode("old-pass"));
        stored.setCreatedAt(java.time.LocalDateTime.of(2020, 1, 1, 0, 0));
        stored.setUpdatedAt(java.time.LocalDateTime.of(2020, 1, 1, 0, 0));
        when(userMapper.selectByUsername("rock")).thenReturn(stored);
        authenticateAs("rock");

        service.changePassword("old-pass", "new-pass-123");

        assertThat(stored.getUpdatedAt())
                .as("改完密码 updatedAt 还是创建时间，等于审计上看不出这次改动")
                .isAfter(stored.getCreatedAt());
    }

    @Test
    @DisplayName("新密码正好 6 位必须放行：边界是「小于 6」，不是「小于等于 6」")
    void changePasswordAcceptsExactlySixChars() {
        User stored = existingUser();
        stored.setPassword(passwordEncoder.encode("old-pass"));
        when(userMapper.selectByUsername("rock")).thenReturn(stored);
        authenticateAs("rock");

        assertThat(service.changePassword("old-pass", "123456")).isTrue();

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).updateById(captor.capture());
        assertThat(passwordEncoder.matches("123456", captor.getValue().getPassword())).isTrue();
    }

    @Test
    @DisplayName("用户已被删除、但手里 token 还没过期时，改密给明确提示而不是 NPE")
    void changePasswordFailsCleanlyWhenUserIsGone() {
        when(userMapper.selectByUsername("ghost")).thenReturn(null);
        authenticateAs("ghost");

        assertThatThrownBy(() -> service.changePassword("any", "new-pass-123"))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("当前用户不存在");
        verify(userMapper, never()).updateById(any(User.class));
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
        assertThatThrownBy(() -> service.changePassword("old-pass", null))
                .hasMessageContaining("新密码长度不能小于6位");
        verify(userMapper, never()).updateById(any(User.class));
    }

    // ---------------------------------------------------------------- 登出

    @Test
    @DisplayName("登出把 token 记入黑名单，重复登出不会炸")
    void logoutBlacklistsToken() {
        when(tokenProvider.getExpirationMillis("token-abc"))
                .thenReturn(System.currentTimeMillis() + 60_000L);

        service.logout("Bearer token-abc");
        assertThat(AuthServiceImpl.isTokenInvalidated("token-abc"))
                .as("存进黑名单的必须是裸 token，带 Bearer 前缀会导致过滤器查不到")
                .isTrue();

        service.logout("token-abc");
        assertThat(AuthServiceImpl.isTokenInvalidated("token-abc")).isTrue();
        assertThat(AuthServiceImpl.isTokenInvalidated("other-token")).isFalse();
    }

    @Test
    @DisplayName("黑名单按 token 自己的过期时间回收，不会无限增长")
    void invalidatedTokenIsRecycledAfterItExpires() throws InterruptedException {
        when(tokenProvider.getExpirationMillis("short-lived"))
                .thenReturn(System.currentTimeMillis() + 30L);

        service.logout("short-lived");
        assertThat(AuthServiceImpl.isTokenInvalidated("short-lived")).isTrue();

        Thread.sleep(60L);
        assertThat(AuthServiceImpl.isTokenInvalidated("short-lived"))
                .as("过期的黑名单记录必须被清掉并放行——它本来也已经过不了 validateToken")
                .isFalse();
    }

    @Test
    @DisplayName("已经过期的 token 登录出时不进黑名单（没有意义）")
    void logoutSkipsAlreadyExpiredToken() {
        when(tokenProvider.getExpirationMillis("stale"))
                .thenReturn(System.currentTimeMillis() - 1L);

        service.logout("stale");

        assertThat(AuthServiceImpl.isTokenInvalidated("stale")).isFalse();
    }

    @Test
    @DisplayName("解析不了的 token 登出时安静跳过，不让登出接口 500")
    void logoutToleratesUnparseableToken() {
        when(tokenProvider.getExpirationMillis("garbage"))
                .thenThrow(new IllegalArgumentException("Malformed JWT"));

        service.logout("garbage");

        assertThat(AuthServiceImpl.isTokenInvalidated("garbage")).isFalse();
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


    @Test
    @DisplayName("注册时用户名与邮箱先 trim 再查重：\"  alice  \" 撞的是 alice 那条")
    void registerTrimsUsernameAndEmail() {
        when(userMapper.selectByUsername("alice")).thenReturn(null);
        when(userMapper.selectByEmail("alice@example.com")).thenReturn(null);

        service.register(userWith("  alice  ", "pw123456", "  alice@example.com  "));

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).insert(captor.capture());
        assertThat(captor.getValue().getUsername()).isEqualTo("alice");
        assertThat(captor.getValue().getEmail()).isEqualTo("alice@example.com");
        verify(userMapper).selectByUsername("alice");
        verify(userMapper).selectByEmail("alice@example.com");
    }

    @Test
    @DisplayName("全空白的用户名被拦：原来 isEmpty() 放过了 \"   \"，库里多一个登录不进去的垃圾账号")
    void registerRejectsWhitespaceOnlyUsername() {
        assertThatThrownBy(() -> service.register(userWith("   ", "pw123456", "a@b.com")))
                .hasMessageContaining("用户名不能为空");
        verify(userMapper, never()).insert(any(User.class));
    }

    @Test
    @DisplayName("用户名/邮箱超过列宽在入库前拒：原来 MySQL 抛 Data too long，对外是 500")
    void registerRejectsOverlongFields() {
        assertThatThrownBy(() -> service.register(userWith("z".repeat(101), "pw123456", "a@b.com")))
                .hasMessageContaining("用户名长度不能超过 100");
        assertThatThrownBy(() -> service.register(
                userWith("alice", "pw123456", "a".repeat(250) + "@b.com")))
                .hasMessageContaining("邮箱长度不能超过 255");
        verify(userMapper, never()).insert(any(User.class));
    }

    @Test
    @DisplayName("长度校验是「超过」才拒：正好 100 的用户名、正好 255 的邮箱都要放行")
    void registerAcceptsExactColumnWidth() {
        String username = "u".repeat(100);
        String email = "e".repeat(249) + "@b.com";
        assertThat(username).hasSize(100);
        assertThat(email).hasSize(255);
        when(userMapper.selectByUsername(username)).thenReturn(null);
        when(userMapper.selectByEmail(email)).thenReturn(null);

        service.register(userWith(username, "pw123456", email));

        verify(userMapper).insert(any(User.class));
    }

    @Test
    @DisplayName("注册返回的就是落库那个对象：返回 null 会让调用方回填 id 时 NPE")
    void registerReturnsSavedUser() {
        when(userMapper.selectByUsername("alice")).thenReturn(null);
        when(userMapper.selectByEmail("alice@example.com")).thenReturn(null);

        User input = userWith("alice", "pw123456", "alice@example.com");
        User returned = service.register(input);

        assertThat(returned).isSameAs(input);
        assertThat(returned.getPassword()).startsWith("$2");
    }

    @Test
    @DisplayName("并发注册撞唯一索引：DuplicateKeyException 翻成 409，不是 500")
    void registerTranslatesDuplicateKeyIntoConflict() {
        when(userMapper.selectByUsername("alice")).thenReturn(null);
        when(userMapper.selectByEmail("alice@example.com")).thenReturn(null);
        when(userMapper.insert(any(User.class)))
                .thenThrow(new DuplicateKeyException("Duplicate entry 'alice' for key 'users.uk_users_username'"));

        assertThatThrownBy(() -> service.register(userWith("alice", "pw123456", "alice@example.com")))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("用户名或邮箱已被注册");
    }

    @Test
    @DisplayName("重复的用户名/邮箱按 409 抛，而不是 400：请求合法，只是撞了已有资源")
    void registerDuplicatesAreConflicts() {
        when(userMapper.selectByUsername("rock")).thenReturn(existingUser());

        assertThatThrownBy(() -> service.register(userWith("rock", "pw123456", "other@example.com")))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("用户名已存在");
    }

    @Test
    @DisplayName("密码不 trim：前后带空格的密码原样参与哈希，登录时也得原样输入")
    void registerKeepsPasswordSpaces() {
        when(userMapper.selectByUsername("alice")).thenReturn(null);
        when(userMapper.selectByEmail("alice@example.com")).thenReturn(null);

        service.register(userWith("alice", " pw 123456 ", "alice@example.com"));

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).insert(captor.capture());
        assertThat(passwordEncoder.matches(" pw 123456 ", captor.getValue().getPassword())).isTrue();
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
