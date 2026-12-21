package org.asura.mybatisplus.druid.dynamic.datasource.tenant;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.asura.mybatisplus.druid.dynamic.datasource.config.TenantProperties;
import org.asura.mybatisplus.druid.dynamic.datasource.web.Problems;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * 从请求头取租户，校验后放进线程上下文，请求结束**必须**清理。
 * <p>
 * 原实现只在 preHandle 里 set，从不清理：Tomcat 线程复用后，下一个没带 tenantId 的请求
 * 会莫名其妙查到上一个租户的库。这里用 filter + finally 放到最外层，保证进出成对。
 */
@Component
public class TenantFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(TenantFilter.class);

    private final TenantRegistry registry;
    private final TenantProperties properties;

    public TenantFilter(TenantRegistry registry, TenantProperties properties) {
        this.registry = registry;
        this.properties = properties;
    }

    /** 不参与租户解析的基础设施路径，按"路径段"匹配。 */
    private static final List<String> SKIPPED_PREFIXES = List.of("/druid", "/actuator");

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        if (path.equals("/favicon.ico")) {
            return true;
        }
        // 用 equals / 带斜杠的前缀，而不是裸 startsWith：后者会把 /druidx、/actuator-admin
        // 这类业务路由一起放过，而这些路径一旦被放过就不校验租户，查询会静默落到主库
        return SKIPPED_PREFIXES.stream()
                .anyMatch(prefix -> path.equals(prefix) || path.startsWith(prefix + "/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String key = request.getHeader(properties.header());
        key = (key == null || key.isBlank()) ? registry.primary() : key.trim();

        if (!registry.exists(key)) {
            // 过滤器在 MVC 之前，异常处理器接不到，只能自己写；但信封必须和 ApiExceptionHandler
            // 出来的逐字段一致（同一个 Problems 工厂），否则客户端会看到"两种 404"
            Problems.write(response, Problems.of(HttpStatus.NOT_FOUND,
                    "租户不存在：" + key, request.getRequestURI()));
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
