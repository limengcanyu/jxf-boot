package org.asura.skywalking.web;

import jakarta.servlet.FilterChain;
import org.asura.skywalking.util.TraceIds;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 把当前 traceId 写进响应头 {@code X-Trace-Id}。
 *
 * <p>这是链路追踪落地最实用的一条：出问题时用户能报出 traceId，运维拿它去 SkyWalking UI
 * 直接定位那一笔调用。没拿到真实 trace 时统一写 {@code N/A}，不写空串、也不把
 * agent 的内部占位符 {@code Ignored_Trace} 露出去（详见 {@link TraceIds}）。
 *
 * <p>取值必须走 {@link TraceIds#current()} 兜底，直接 {@code TraceContext.traceId()}
 * 在无 agent 时可能把头写成 {@code null}（Servlet 会把它写成字面量 "null"）。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdResponseFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Trace-Id";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        response.setHeader(HEADER, TraceIds.current());
        filterChain.doFilter(request, response);
    }
}
