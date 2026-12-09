package org.asura.mybatis.plus.audit;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 从请求头读操作人，写进 {@link OperatorContext}，请求结束一定清理。
 * <p>
 * 这只是示例：真实系统里操作人来自认证后的 SecurityContext，请求头可被任意伪造。
 * 保留这个过滤器是为了让"审计日志里能写清是谁做的"这条链路可跑通。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class OperatorContextFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String id = request.getHeader("X-Operator-Id");
        String name = request.getHeader("X-Operator-Name");
        try {
            if (id != null && !id.isBlank()) {
                OperatorContext.set(new Operator(id, name == null || name.isBlank() ? id : name));
            }
            filterChain.doFilter(request, response);
        } finally {
            OperatorContext.clear();
        }
    }
}
