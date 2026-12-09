package org.asura.mybatisplus.druid.dynamic.datasource.tenant;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.asura.mybatisplus.druid.dynamic.datasource.config.TenantProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.Map;

/**
 * 从请求头取租户，校验后放进线程上下文，请求结束**必须**清理。
 * <p>
 * 原实现只在 preHandle 里 set，从不清理：Tomcat 线程复用后，下一个没带 tenantId 的请求
 * 会莫名其妙查到上一个租户的库。这里用 filter + finally 放到最外层，保证进出成对。
 */
@Component
public class TenantFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(TenantFilter.class);
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final TenantRegistry registry;
    private final TenantProperties properties;

    public TenantFilter(TenantRegistry registry, TenantProperties properties) {
        this.registry = registry;
        this.properties = properties;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.startsWith("/druid") || path.startsWith("/actuator") || path.equals("/favicon.ico");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String key = request.getHeader(properties.header());
        key = (key == null || key.isBlank()) ? registry.primary() : key.trim();

        if (!registry.exists(key)) {
            // 过滤器在 MVC 之前，异常处理器接不到，这里直接写 problem+json
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            response.setContentType("application/problem+json;charset=UTF-8");
            MAPPER.writeValue(response.getOutputStream(), Map.of(
                    "type", "about:blank",
                    "title", "Tenant Not Found",
                    "status", 404,
                    "detail", "租户不存在：" + key,
                    "instance", request.getRequestURI()));
            log.debug("未知租户被拒绝：{} -> {}", key, request.getRequestURI());
            return;
        }

        TenantContext.push(key);
        try {
            chain.doFilter(request, response);
        } finally {
            TenantContext.poll();
        }
    }
}
