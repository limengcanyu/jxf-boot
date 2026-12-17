package org.asura.postgresql.tenant;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import org.asura.postgresql.config.AsuraDataProperties;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 从请求头 {@code X-Tenant-Id} 取租户，写入 {@link TenantContext}，请求结束时务必清理。
 *
 * <p>线程是池化的：不清理会导致下一个请求（可能是别的租户）拿到上一个租户的身份，
 * 这类串号问题极难排查。</p>
 */
@Component
@Order(1)
public class TenantFilter extends OncePerRequestFilter {

    public static final String TENANT_HEADER = "X-Tenant-Id";

    /**
     * 租户标识的合法形态，与 {@code company.tenant_id varchar(32)} 的宽度对齐。
     *
     * <p>不校验的后果不是"不安全"而是"错误发生在很晚的位置"：超长租户头会在 insert 时撞列宽变成 500，
     * 带空格或奇怪字符的租户头能写进库却永远匹配不到数据，看起来像"数据莫名消失"。挡在入口，
     * 客户端拿到的是明确的 400。</p>
     *
     * <p>注意这只是格式校验：<b>租户身份的可信边界在网关/认证层</b>，
     * 生产环境应从登录主体取租户，而不是无条件信任请求头。</p>
     */
    private static final Pattern TENANT_ID_PATTERN = Pattern.compile("[A-Za-z0-9_-]{1,32}");

    private final String defaultTenantId;

    public TenantFilter(AsuraDataProperties properties) {
        this.defaultTenantId = properties.defaultTenantId();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String tenantId = request.getHeader(TENANT_HEADER);
        if (tenantId == null || tenantId.isBlank()) {
            tenantId = defaultTenantId;
        } else {
            tenantId = tenantId.trim();
            if (!TENANT_ID_PATTERN.matcher(tenantId).matches()) {
                rejectInvalidTenant(response);
                return;
            }
        }

        TenantContext.set(tenantId);
        try {
            chain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }

    /** 非法租户头直接 400，不进业务链路（此时还没写过上下文，也就不需要清理） */
    private void rejectInvalidTenant(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
        response.setContentType("application/problem+json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"租户标识不合法\",\"status\":400,"
                + "\"detail\":\"X-Tenant-Id 只允许字母、数字、下划线和短横线，长度 1-32\"}");
    }
}