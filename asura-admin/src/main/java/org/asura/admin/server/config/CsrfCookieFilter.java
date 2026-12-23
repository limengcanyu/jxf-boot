package org.asura.admin.server.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 让每个响应都把 CSRF token 落到 cookie 上。
 *
 * <p>Spring Security 6 起 token 是"延迟加载"的：{@code CsrfFilter} 只把 {@code CsrfToken}
 * 包成一个 supplier 放进请求属性，真正生成并 {@code saveToken}（也就是写 cookie）
 * 必须有人调 {@code getToken()}。而 GET 请求根本不做 CSRF 校验，于是出现这个局面：
 * 浏览器打开控制台首页，一个 cookie 都没有，前端 axios 读不到 {@code XSRF-TOKEN}，
 * 后面每个 POST/DELETE 都 403——页面能打开、能看，一个按钮都点不动。
 *
 * <p>这个 filter 的唯一职责就是把那个懒值提前取出来。SBA 官方文档里的 SPA 配置也是这么做的。
 */
class CsrfCookieFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // 到这里 CsrfFilter 一定已经放过属性（本模块没有关 CSRF），直接取即可：
        // 触发延迟加载，生成 token 并写进 XSRF-TOKEN cookie
        CsrfToken csrfToken = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        csrfToken.getToken();
        chain.doFilter(request, response);
    }
}