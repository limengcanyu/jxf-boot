package org.asura.ai.security;

import org.asura.ai.entity.Role;
import org.asura.ai.entity.User;
import org.asura.ai.mapper.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 从库里装配 UserDetails，不启 Spring。
 *
 * <p>这里的角色前缀是整条鉴权链的源头：少写 {@code ROLE_}，{@code hasRole("ADMIN")} 永远不成立，
 * 表现为"管理员也进不去后台"。密码字段必须原样带出去，否则 DaoAuthenticationProvider 校验必失败。
 */
class UserDetailsServiceImplTest {

    private final UserMapper userMapper = mock(UserMapper.class);
    private final UserDetailsServiceImpl service = new UserDetailsServiceImpl();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "userMapper", userMapper);
    }

    @Test
    @DisplayName("管理员：用户名、密码原样带出，权限是 ROLE_ADMIN")
    void loadsAdminWithRolePrefix() {
        User user = new User();
        user.setUsername("rock");
        user.setPassword("$2a$04$hash");
        user.setRole(Role.ADMIN);
        when(userMapper.selectByUsername("rock")).thenReturn(user);

        UserDetails details = service.loadUserByUsername("rock");

        assertThat(details.getUsername()).isEqualTo("rock");
        assertThat(details.getPassword()).isEqualTo("$2a$04$hash");
        assertThat(details.getAuthorities())
                .extracting(Object::toString)
                .containsExactly("ROLE_ADMIN");
    }

    @Test
    @DisplayName("普通用户拿到 ROLE_USER，不是 ADMIN")
    void loadsPlainUser() {
        User user = new User();
        user.setUsername("guest");
        user.setPassword("x");
        user.setRole(Role.USER);
        when(userMapper.selectByUsername("guest")).thenReturn(user);

        assertThat(service.loadUserByUsername("guest").getAuthorities())
                .extracting(Object::toString)
                .containsExactly("ROLE_USER");
    }

    @Test
    @DisplayName("用户不存在抛 UsernameNotFoundException，而不是返回 null")
    void missingUserThrows() {
        when(userMapper.selectByUsername("ghost")).thenReturn(null);

        assertThatThrownBy(() -> service.loadUserByUsername("ghost"))
                .isInstanceOf(UsernameNotFoundException.class)
                .hasMessageContaining("ghost");
    }
}