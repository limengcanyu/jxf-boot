package org.asura.security.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 过滤器链上的错误响应：格式与 {@code ApiExceptionHandler} 一致（同为 problem+json）。
 *
 * <p>这里钉的是<b>协议细节</b>，不是文案：401 必须带 {@code WWW-Authenticate}（RFC 6750），
 * 带失败原因时必须给出 {@code error="invalid_token"}，否则客户端无法区分"没带令牌"与"令牌坏了"。</p>
 */
class SecurityProblemWriterTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final SecurityProblemWriter writer = new SecurityProblemWriter(objectMapper);

    private static JsonNode read(MockHttpServletResponse response, ObjectMapper objectMapper) {
        return objectMapper.readTree(response.getContentAsByteArray());
    }

    @Test
    @DisplayName("未认证（无失败原因）：401 + 提示携带令牌 + WWW-Authenticate: Bearer")
    void unauthorizedWithoutFailure() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/users/alice");
        MockHttpServletResponse response = new MockHttpServletResponse();

        writer.unauthorized(request, response);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentType()).isEqualTo("application/problem+json;charset=UTF-8");
        assertThat(response.getHeader("WWW-Authenticate")).isEqualTo("Bearer");
        JsonNode body = read(response, objectMapper);
        assertThat(body.get("title").asString()).isEqualTo("未认证");
        assertThat(body.get("detail").asString()).isEqualTo("该接口需要访问令牌，请在 Authorization 头中携带 Bearer 令牌");
        assertThat(body.get("status").asInt()).isEqualTo(401);
        assertThat(body.get("instance").asString()).isEqualTo("/api/users/alice");
    }

    @Test
    @DisplayName("令牌过期：title/detail 来自 AuthFailure，并标记 invalid_token")
    void unauthorizedExpired() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/users/alice");
        request.setAttribute(JwtAuthenticationFilter.AUTH_FAILURE_ATTRIBUTE, AuthFailure.EXPIRED);
        MockHttpServletResponse response = new MockHttpServletResponse();

        writer.unauthorized(request, response);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getHeader("WWW-Authenticate")).isEqualTo("Bearer error=\"invalid_token\"");
        JsonNode body = read(response, objectMapper);
        assertThat(body.get("title").asString()).isEqualTo(AuthFailure.EXPIRED.title());
        assertThat(body.get("detail").asString()).isEqualTo(AuthFailure.EXPIRED.detail());
    }

    @Test
    @DisplayName("令牌无效：与过期给不同的文案（前端据此决定刷新还是重登）")
    void unauthorizedInvalid() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/admin/users");
        request.setAttribute(JwtAuthenticationFilter.AUTH_FAILURE_ATTRIBUTE, AuthFailure.INVALID);
        MockHttpServletResponse response = new MockHttpServletResponse();

        writer.unauthorized(request, response);

        JsonNode body = read(response, objectMapper);
        assertThat(body.get("title").asString()).isEqualTo("凭据无效");
        assertThat(body.get("title").asString()).isNotEqualTo(AuthFailure.EXPIRED.title());
        // detail 是给用户看的处置建议：两条原因各自钉住原文，不能只拿枚举自己的 detail() 互相比（同源变异会一起变空）
        assertThat(AuthFailure.EXPIRED.detail()).isEqualTo("访问令牌已过期，请刷新或重新登录");
        assertThat(AuthFailure.INVALID.detail()).isEqualTo("访问令牌格式错误、签名不匹配或签发方不符，请重新登录");
    }

    @Test
    @DisplayName("权限不足：403 + problem+json，不带 WWW-Authenticate（403 不是认证问题）")
    void forbidden() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/admin/users");
        MockHttpServletResponse response = new MockHttpServletResponse();

        writer.forbidden(request, response);

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getHeader("WWW-Authenticate")).isNull();
        JsonNode body = read(response, objectMapper);
        assertThat(body.get("title").asString()).isEqualTo("权限不足");
        assertThat(body.get("detail").asString()).isEqualTo("当前身份没有访问该资源的权限");
        assertThat(body.get("instance").asString()).isEqualTo("/api/admin/users");
        assertThat(body.get("status").asInt()).isEqualTo(403);
    }
}