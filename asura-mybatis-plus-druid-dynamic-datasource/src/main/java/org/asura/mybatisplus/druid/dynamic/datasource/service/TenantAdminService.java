package org.asura.mybatisplus.druid.dynamic.datasource.service;

import org.asura.mybatisplus.druid.dynamic.datasource.domain.repository.TenantUserRepository;
import org.asura.mybatisplus.druid.dynamic.datasource.service.dto.RegisterTenantCommand;
import org.asura.mybatisplus.druid.dynamic.datasource.service.dto.TenantSummary;
import org.asura.mybatisplus.druid.dynamic.datasource.tenant.TenantContext;
import org.asura.mybatisplus.druid.dynamic.datasource.tenant.TenantRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 租户运维：列出、开库、下线。所有跨库统计都显式 {@code callWith}，绝不依赖请求线程里残留的上下文。
 */
@Service
public class TenantAdminService {

    /** 统计不出来的统一约定，与 {@link TenantRegistry.PoolSnapshot#unavailable()} 的 -1 保持一致。 */
    static final long UNAVAILABLE_COUNT = -1L;

    private static final Logger log = LoggerFactory.getLogger(TenantAdminService.class);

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
                        countSafely(key),
                        metrics.get(key)))
                .toList();
    }

    /**
     * 单个租户库统计失败不能把整个运维列表打死：这个接口的用途恰恰是"看看哪个租户出了问题"，
     * 它自己 500 就等于把唯一的观察窗口也关掉。池指标来自内存、不连库，照常返回；
     * 只有用户数退化成 {@link #UNAVAILABLE_COUNT}，并在日志里点名是哪个租户。
     */
    private long countSafely(String key) {
        try {
            return TenantContext.callWith(key, userRepository::count);
        } catch (RuntimeException e) {
            log.warn("统计租户 {} 的用户数失败，本次返回 {}：{}", key, UNAVAILABLE_COUNT, e.getMessage());
            return UNAVAILABLE_COUNT;
        }
    }

    public TenantSummary register(RegisterTenantCommand command) {
        registry.register(command.key(), command.displayName());
        try {
            long count = TenantContext.callWith(command.key(), userRepository::count);
            return new TenantSummary(command.key(), false, false, count,
                    registry.metrics().get(command.key()));
        } catch (RuntimeException e) {
            // 开库已经提交（池子、建表、种子都完了），这里失败不撤就是一个半成品：
            // 接口返回 500，库里却多了一个租户，调用方重试还会碰 409。
            rollback(command.key(), e);
            throw e;
        }
    }

    private void rollback(String key, RuntimeException failure) {
        try {
            registry.remove(key);
        } catch (RuntimeException rollbackFailure) {
            failure.addSuppressed(rollbackFailure);
        }
    }

    public void remove(String key) {
        registry.remove(key);
    }
}
