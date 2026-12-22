package org.asura.ai.controller;

import org.asura.ai.entity.Role;
import org.asura.ai.entity.User;
import org.asura.ai.security.JwtTokenProvider;
import org.asura.ai.service.AuthService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 认证接口里除登录/注册之外的三条。
 *
 * <p>登录与注册的放行规则在 {@code SecurityConfigTest} 里已经走过真实过滤链，
 * 这里只补本层：当前用户、改密码、退出。
 */
@WebMvcTest(AuthController.class)
@AutoConfigureMockMvc(addFilters = false)
class AuthControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @Test
    void currentUserComesFromService() throws Exception {
        User me = new User();
        me.setId("u-1");
        me.setUsername("rock");
        me.setRole(Role.ADMIN);
        when(authService.getCurrentUser()).thenReturn(me);

        mvc.perform(get("/api/auth/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("rock"))
                .andExpect(jsonPath("$.role").value("ADMIN"));
    }

    @Test
    void changePasswordPassesBothValues() throws Exception {
        mvc.perform(put("/api/auth/change-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"old\",\"newPassword\":\"newpass\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("密码修改成功"));

        verify(authService).changePassword("old", "newpass");
    }

    @Test
    void logoutForwardsRawAuthorizationHeader() throws Exception {
        mvc.perform(post("/api/auth/logout").header("Authorization", "Bearer abc.def.ghi"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("退出成功"));

        // 剥 "Bearer " 前缀是 service 的活，controller 原样往下传
        verify(authService).logout("Bearer abc.def.ghi");
    }

    @Test
    @DisplayName("注册体里带 id / role 这类不认识的字段：400 当场点名，不进服务层")
    void registerRejectsUnknownFields() throws Exception {
        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"password\":\"pw123456\","
                                + "\"email\":\"a@b.com\",\"id\":\"forged-id\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("请求体包含未知字段：id，请检查字段拼写"))
                .andExpect(jsonPath("$.field").value("id"));

        verify(authService, never()).register(any(User.class));
    }

    @Test
    @DisplayName("注册只透传三个字段：DTO 里已 trim，主键与角色都是空的")
    void registerForwardsOnlyWhitelistedFields() throws Exception {
        User created = new User();
        created.setId("u-9");
        created.setUsername("alice");
        created.setEmail("a@b.com");
        created.setRole(Role.USER);
        when(authService.register(any(User.class))).thenReturn(created);

        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"  alice  \",\"password\":\"pw123456\","
                                + "\"email\":\"  a@b.com  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.username").value("alice"))
                .andExpect(jsonPath("$.user.role").value("USER"));

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(authService).register(captor.capture());
        assertThat(captor.getValue().getUsername()).as("DTO 已 trim").isEqualTo("alice");
        assertThat(captor.getValue().getEmail()).isEqualTo("a@b.com");
        assertThat(captor.getValue().getId()).as("主键不能被请求体指定").isNull();
        assertThat(captor.getValue().getRole()).as("角色只能由服务层给").isNull();
    }

    @Test
    @DisplayName("注册参数不合法：400 + details 逐字段点名，不是 200 也不是 500")
    void registerValidationFailureIs400() throws Exception {
        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"   \",\"password\":\"123\",\"email\":\"nope\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("参数校验失败"))
                .andExpect(jsonPath("$.details.username").value("用户名不能为空"))
                .andExpect(jsonPath("$.details.password").exists())
                .andExpect(jsonPath("$.details.email").value("邮箱格式不正确"));

        verify(authService, org.mockito.Mockito.never()).register(any(User.class));
    }
}
