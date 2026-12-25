package org.asura.ai.config;

import org.asura.ai.controller.AdminController;
import org.asura.ai.controller.AuthController;
import org.asura.ai.entity.Role;
import org.asura.ai.entity.User;
import org.asura.ai.mapper.UserMapper;
import org.asura.ai.security.JwtTokenProvider;
import org.asura.ai.security.UserDetailsServiceImpl;
import org.asura.ai.service.AuthService;
import org.asura.ai.service.OperationLogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 安全规则本身，走完整过滤链（与 DocumentControllerTest 相反，那边 addFilters = false）。
 *
 * <p>这几条规则配错的后果都不轻：登录接口被拦就是永远登不上；
 * 未认证响应体不是 JSON 形状，前端统一拦截器会解析失败；
 * {@code /api/admin/**} 少配 {@code hasRole} 就是普通用户能看全站用户表。
 */
@WebMvcTest(controllers = {AdminController.class, AuthController.class})
@Import(SecurityConfig.class)
class SecurityConfigTest {

    @Autowired
    private WebApplicationContext context;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private UserDetailsServiceImpl userDetailsService;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private UserMapper userMapper;

    @MockitoBean
    private OperationLogService operationLogService;

    private MockMvc mvc;

    @Autowired
    private org.springframework.security.web.FilterChainProxy filterChainProxy;

    @Autowired
    private org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    @Autowired
    private org.springframework.security.authentication.AuthenticationManager authenticationManager;

    @Test
    @DisplayName("三个安全 Bean 必须真的建出来：返回 null 时启动不报错、运行期全部 500")
    void securityBeansAreNotNull() {
        assertThat(passwordEncoder).isInstanceOf(org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder.class);
        assertThat(authenticationManager).isNotNull();
        assertThat(filterChainProxy).isNotNull();
        assertThat(filterChainProxy.getFilterChains()).isNotEmpty();
    }

    /**
     * 只装 Security 的过滤链，不装 {@code @AutoConfigureMockMvc} 默认加进去的裸 Filter。
     *
     * <p>{@code JwtAuthenticationFilter} 是 {@code @Component}，自动配置会把它当普通 Servlet Filter
     * 放在 Security 链之前先跑一遍：那一遍设置进 {@link SecurityContextHolder} 的认证，紧接着被链首的
     * {@code SecurityContextHolderFilter} 清掉；等真正进到链内，{@code OncePerRequestFilter} 的"已执行"
     * 标记又让第二遍直接跳过，于是任何令牌都换来 401。用 {@code webAppContextSetup}（默认不加 Filter bean）
     * 配合 {@code springSecurity()} 可以只保留链内那一份。
     */
    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    /**
     * 让过滤器认这个令牌。不用 {@code @WithMockUser}：链是 STATELESS 的，
     * Spring 用 {@code NullSecurityContextRepository}，注解塞进去的上下文读不到。
     * 走真实 Authorization 头反而更接近线上，也顺带覆盖了过滤器与规则的衔接。
     */
    private void stubToken(String token, String role) {
        when(jwtTokenProvider.validateToken(token)).thenReturn(true);
        when(jwtTokenProvider.getUsernameFromToken(token)).thenReturn(role.toLowerCase() + "-user");
        when(jwtTokenProvider.getRoleFromToken(token)).thenReturn(role);
    }

    @Test
    @DisplayName("登录与注册不需要认证就能进 controller")
    void authEndpointsArePublic() throws Exception {
        when(authService.login("rock", "pw")).thenReturn(Map.of("token", "t"));
        when(authService.register(any(User.class))).thenAnswer(inv -> {
            // 真实的 register 会补默认角色；这里照做，否则 controller 里的 Map.of 遇到 null 值会抛 NPE
            User u = inv.getArgument(0);
            u.setId("u-1");
            u.setRole(Role.USER);
            return u;
        });

        mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"rock\",\"password\":\"pw\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").value("t"));

        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"rock\",\"password\":\"pw123456\",\"email\":\"r@e.c\"}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("未认证访问受保护路径：401 且响应体是约定的 JSON")
    void unauthenticatedRequestGetsJson401() throws Exception {
        mvc.perform(get("/api/admin/users"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("请先登录"));
    }

    @Test
    @DisplayName("普通用户访问管理接口是 403，不是 401")
    void userRoleCannotReachAdmin() throws Exception {
        stubToken("user-token", "USER");

        mvc.perform(get("/api/admin/users").header("Authorization", "Bearer user-token"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("ADMIN 可以访问管理接口")
    void adminRoleReachesAdmin() throws Exception {
        stubToken("admin-token", "ADMIN");
        when(userMapper.selectPage(any(), any()))
                .thenReturn(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<User>(1, 10));

        mvc.perform(get("/api/admin/users").header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("未在放行清单里的路径一律要求认证")
    void everythingElseRequiresAuthentication() throws Exception {
        mvc.perform(get("/api/documents"))
                .andExpect(status().isUnauthorized());
    }
}