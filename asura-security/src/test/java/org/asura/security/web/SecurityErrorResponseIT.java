package org.asura.security.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.asura.security.security.JwtTokenService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.asura.test.container.AbstractMySQLIntegrationTest;

/**
 * 过滤器链拒绝请求时的响应形状。
 *
 * <p>与 {@code AuthorizationIT} 的区别：这里不启动服务器、不登录，用 {@code @WithMockUser}
 * 直接构造"已认证/未认证"两种情形，专门验证 EntryPoint 与 AccessDeniedHandler 这两个
 * 在 {@code SecurityConfig} 里以 lambda 形式注册的回调确实被调用——它们没有被覆盖时，
 * 缺的正是客户端唯一能看到的错误信息。</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
class SecurityErrorResponseIT extends AbstractMySQLIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenService tokenService;

    @Test
    @DisplayName("未认证访问受保护接口 → 401 + problem+json + WWW-Authenticate")
    void unauthenticatedGetsProblemDetail() throws Exception {
        mockMvc.perform(get("/api/users/alice"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.title").value("未认证"));
    }

    @Test
    @DisplayName("普通用户访问管理端 → 403「权限不足」，不是 401")
    void forbiddenForNonAdmin() throws Exception {
        // STATELESS 配置下 @WithMockUser 放进 holder 的上下文不会被 SecurityContextHolderFilter 读回
        // （它只认 repository，而无状态时 repository 是空的），所以这里必须带真实令牌
        String token = tokenService.issue("alice", java.util.List.of("ROLE_USER")).value();

        mockMvc.perform(get("/api/admin/users").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.title").value("权限不足"));
    }

    @Test
    @DisplayName("已认证但路径不存在 → 404 中文信封，不是框架那句 No static resource")
    void authenticatedUnknownPathReturnsChineseNotFound() throws Exception {
        // 未认证时 /api/** 先被 401 拦下，所以这条必须带令牌才走得到 404 分支。
        String token = tokenService.issue("alice", java.util.List.of("ROLE_USER")).value();

        mockMvc.perform(get("/api/nope").header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.title").value("资源不存在"))
                .andExpect(jsonPath("$.detail").value("资源不存在：/api/nope"));
    }

    @Test
    @DisplayName("Content-Type 不支持 → 415 中文信封")
    void unsupportedMediaTypeReturnsChineseTitle() throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/auth/login")
                        .contentType(org.springframework.http.MediaType.TEXT_PLAIN)
                        .content("x"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.title").value("请求内容类型不支持"));
    }

    @Test
    @DisplayName("首页不需要令牌（permitAll 规则没被 /api/** 吞掉）")
    void rootIsPublic() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk());
    }
}