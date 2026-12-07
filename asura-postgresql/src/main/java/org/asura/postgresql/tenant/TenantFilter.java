package org.asura.postgresql.tenant;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.asura.postgresql.config.AsuraDataProperties;
import org.asura.postgresql.tenant.TenantContext;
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

    private final String defaultTenantId;

    public TenantFilter(AsuraDataProperties properties) {
        this.defaultTenantId = properties.defaultTenantId();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String tenantId = request.getHeader(TENANT_HEADER);
        TenantContext.set(tenantId == null || tenantId.isBlank() ? defaultTenantId : tenantId);
        try {
            chain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }
}