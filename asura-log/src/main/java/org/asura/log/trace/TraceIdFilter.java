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
import java.util.regex.Pattern;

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

    /** 沿用的上游 traceId 最长这么多字符，ULID 是 26、UUID 是 36，留足余量。 */
    public static final int MAX_TRACE_ID_LENGTH = 64;

    /**
     * 允许沿用的上游 traceId 字符集：字母、数字、{@code . _ -}。
     *
     * <p>只认这些字符的原因和 {@code SensitiveDataUtils.isSafeIpLiteral} 一样——这个值会被原样
     * 写进<b>每一条</b>日志的 MDC 和响应头，一个 8KB 的 header 或带控制字符的串能把整份日志毁掉。
     */
    private static final Pattern SAFE_TRACE_ID = Pattern.compile("[A-Za-z0-9._-]+");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String upstream = request.getHeader(TRACE_ID_HEADER);
        String traceId = isUsableTraceId(upstream) ? upstream : UlidGenerator.generate();
        MDC.put(TRACE_ID, traceId);
        response.setHeader(TRACE_ID_HEADER, traceId);
        try {
            chain.doFilter(request, response);
        } finally {
            // 线程池复用线程，必须清理，否则下一个请求会带上别人的 traceId
            MDC.remove(TRACE_ID);
        }
    }

    /**
     * 上游给的 traceId 能不能直接用。
     *
     * <p>原来只判空就照单全收：客户端随手塞一个 8KB 的串，它就会进 MDC、进响应头、
     * 进这一请求的每一条日志。HTTP 头本身挡不住超长和可打印的怪字符（空格、{@code |}、制表符都合法），
     * 而日志是要被人和采集器解析的。<b>不合格就自己生成一个</b>，跨服务串联断一次，
     * 远好过让一份日志不可读。
     */
    private static boolean isUsableTraceId(String traceId) {
        return traceId != null
                && !traceId.isBlank()
                && traceId.length() <= MAX_TRACE_ID_LENGTH
                && SAFE_TRACE_ID.matcher(traceId).matches();
    }
}
