package org.asura.camunda.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 两条安全链的行为：/api/** 无状态 + Basic 401，其余走表单登录。
 * 只加载 Web 层，不启 Camunda 引擎，所以用 @WebMvcTest + 探针控制器。
 */
@WebMvcTest(controllers = SecurityConfigTest.ProbeController.class)
@Import({SecurityConfig.class, SecurityConfigTest.SecuritySlice.class, SecurityConfigTest.ProbeController.class})
class SecurityConfigTest {

    private static final String WORKFLOW_USER = "workflow-user";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DataSource dataSource;

    @MockitoBean
    private UserDetailsService userDetailsService;

    @Test
    @DisplayName("/api/** 未认证：401 + Basic 质询，不是 302 跳登录页")
    void apiRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/probe"))
                .andExpect(status().isUnauthorized())
                .andExpect(result -> {
                    String challenge = result.getResponse().getHeader(HttpHeaders.WWW_AUTHENTICATE);
                    org.assertj.core.api.Assertions.assertThat(challenge).contains("Basic").contains("asura-camunda");
                });
    }

    @Test
    @DisplayName("/api/** 认证通过且角色正确：200")
    void apiAllowsWorkflowUser() throws Exception {
        stubUser("ROLE_WORKFLOW_USER");

        mockMvc.perform(get("/api/probe").header(HttpHeaders.AUTHORIZATION, basic("alice", "pwd")))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("/api/** 认证通过但缺 WORKFLOW_USER 角色：403")
    void apiRejectsWrongRole() throws Exception {
        stubUser("ROLE_OTHER");

        mockMvc.perform(get("/api/probe").header(HttpHeaders.AUTHORIZATION, basic("alice", "pwd")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("非 /api 路径未认证：表单登录链把它 302 到 /login")
    void webChainRedirectsToLogin() throws Exception {
        mockMvc.perform(get("/probe"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    @Test
    @DisplayName("/error 放行：直接进错误处理（500），不会因为要认证被 302 到登录页")
    void errorPathIsPublic() throws Exception {
        mockMvc.perform(get("/error")).andExpect(status().is5xxServerError());
    }

    @Test
    @DisplayName("用户查询走库里的 users/authorities 表（JdbcUserDetailsManager）")
    void userDetailsServiceIsJdbcBacked() {
        var userDetailsService = new SecurityConfig().userDetailsService(dataSource);

        org.assertj.core.api.Assertions.assertThat(userDetailsService)
                .isInstanceOf(org.springframework.security.provisioning.JdbcUserDetailsManager.class);
    }

    @Test
    @DisplayName("密码编码器是 Delegating 版本，能识别 {bcrypt} 前缀")
    void passwordEncoderDelegates() {
        PasswordEncoder encoder = new SecurityConfig().passwordEncoder();

        String encoded = encoder.encode("pwd");
        org.assertj.core.api.Assertions.assertThat(encoder.matches("pwd", encoded)).isTrue();
        org.assertj.core.api.Assertions.assertThat(encoder.upgradeEncoding(encoded)).isFalse();
    }

    private void stubUser(String authority) {
        UserDetails user = User.withUsername("alice").password("{noop}pwd").authorities(authority).build();
        when(userDetailsService.loadUserByUsername("alice")).thenReturn(user);
    }

    private static String basic(String user, String password) {
        return "Basic " + Base64.getEncoder()
                .encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
    }

    /** 切片里没有 SecurityAutoConfiguration 的 @EnableWebSecurity，手动打开以提供 HttpSecurity。 */
    @org.springframework.boot.test.context.TestConfiguration
    @org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
    static class SecuritySlice {
    }

    @RestController
    static class ProbeController {

        @GetMapping("/api/probe")
        String api() {
            return "api-ok";
        }

        @GetMapping("/probe")
        String web() {
            return "web-ok";
        }
    }
}