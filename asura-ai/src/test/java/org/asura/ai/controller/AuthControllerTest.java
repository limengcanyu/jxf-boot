package org.asura.ai.controller;

import org.asura.ai.entity.Role;
import org.asura.ai.entity.User;
import org.asura.ai.security.JwtTokenProvider;
import org.asura.ai.service.AuthService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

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
}