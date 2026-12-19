package org.asura.log.trace;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.asura.common.util.UlidGenerator;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 给每个请求分配 traceId，写进 MDC 并回写到响应头。
 *
 * <p>不用 tlog：tlog 2.0.0 的 logback 增强类与 logback 1.6 二进制不兼容，也没有更新版本。
 * 需求本身只是"同一请求的所有日志能串起来"，MDC 三行就够，还省掉一个会随 logback 升级
 * 反复踩坑的依赖。traceId 用 ULID：26 字符、可按时间排序，比 UUID 短且能看出生成时刻。
 *
 * <p>使用方只要在自己的 logback pattern 里写 {@code %X{traceId:-}} 即可，没有 traceId 时显示 {@code -}。
 * 引用本模块（asura-log）就会自动注册，无需额外配置。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    /** MDC 键名，与 logback pattern 里的 %X{} 对应。 */
    public static final String TRACE_ID = "traceId";

    /** 上游如果已经带了 traceId（网关透传），沿用它，保证跨服务串联。 */
    public static final String TRACE_ID_HEADER = "X-Trace-Id";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String traceId = request.getHeader(TRACE_ID_HEADER);
        if (traceId == null || traceId.isBlank()) {
            traceId = UlidGenerator.generate();
        }
        MDC.put(TRACE_ID, traceId);
        response.setHeader(TRACE_ID_HEADER, traceId);
        try {
            chain.doFilter(request, response);
        } finally {
            // 线程池复用线程，必须清理，否则下一个请求会带上别人的 traceId
            MDC.remove(TRACE_ID);
        }
    }
}
