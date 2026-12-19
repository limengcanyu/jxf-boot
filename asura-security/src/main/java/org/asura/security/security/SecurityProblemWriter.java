package org.asura.security.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;

/**
 * 在过滤器链上直接产出 RFC 9457 错误体。
 * <p>
 * Spring Security 的默认行为是回一个空的 403（没有登录页、没开 httpBasic 时），
 * 客户端既分不清 401/403，也拿不到任何原因。这里统一成 problem+json，
 * 并带上 {@code WWW-Authenticate} —— RFC 6750 要求 401 必须给出这个头。
 */
@Component
public class SecurityProblemWriter {

    private final ObjectMapper objectMapper;

    public SecurityProblemWriter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public void unauthorized(HttpServletRequest request, HttpServletResponse response) throws IOException {
        AuthFailure failure = (AuthFailure) request.getAttribute(JwtAuthenticationFilter.AUTH_FAILURE_ATTRIBUTE);

        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.UNAUTHORIZED);
        problem.setInstance(URI.create(request.getRequestURI()));
        if (failure == null) {
            problem.setTitle("未认证");
            problem.setDetail("该接口需要访问令牌，请在 Authorization 头中携带 Bearer 令牌");
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        } else {
            problem.setTitle(failure.title());
            problem.setDetail(failure.detail());
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"invalid_token\"");
        }
        write(response, problem);
    }

    public void forbidden(HttpServletRequest request, HttpServletResponse response) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.FORBIDDEN);
        problem.setTitle("权限不足");
        problem.setDetail("当前身份没有访问该资源的权限");
        problem.setInstance(URI.create(request.getRequestURI()));
        write(response, problem);
    }

    private void write(HttpServletResponse response, ProblemDetail problem) throws IOException {
        response.setStatus(problem.getStatus());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getOutputStream(), problem);
    }
}