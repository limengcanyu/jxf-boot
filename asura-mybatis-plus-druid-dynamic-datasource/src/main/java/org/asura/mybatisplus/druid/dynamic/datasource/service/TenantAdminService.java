package org.asura.mybatisplus.druid.dynamic.datasource.service;

import org.asura.mybatisplus.druid.dynamic.datasource.domain.repository.TenantUserRepository;
import org.asura.mybatisplus.druid.dynamic.datasource.service.dto.RegisterTenantCommand;
import org.asura.mybatisplus.druid.dynamic.datasource.service.dto.TenantSummary;
import org.asura.mybatisplus.druid.dynamic.datasource.tenant.TenantContext;
import org.asura.mybatisplus.druid.dynamic.datasource.tenant.TenantRegistry;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 租户运维：列出、开库、下线。所有跨库统计都显式 {@code callWith}，绝不依赖请求线程里残留的上下文。
 */
@Service
public class TenantAdminService {

    private final TenantRegistry registry;
    private final TenantUserRepository userRepository;

    public TenantAdminService(TenantRegistry registry, TenantUserRepository userRepository) {
        this.registry = registry;
        this.userRepository = userRepository;
    }

    public List<TenantSummary> list() {
        Map<String, TenantRegistry.PoolSnapshot> metrics = registry.metrics();
        return registry.keys().stream()
                .map(key -> new TenantSummary(
                        key,
                        key.equals(registry.primary()),
                        registry.isBuiltin(key),
                        TenantContext.callWith(key, userRepository::count),
                        metrics.get(key)))
                .toList();
    }

    public TenantSummary register(RegisterTenantCommand command) {
        registry.register(command.key(), command.displayName());
        long count = TenantContext.callWith(command.key(), userRepository::count);
        return new TenantSummary(command.key(), false, false, count, registry.metrics().get(command.key()));
    }

    public void remove(String key) {
        registry.remove(key);
    }
}
