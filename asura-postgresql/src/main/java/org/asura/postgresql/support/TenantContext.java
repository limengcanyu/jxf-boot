package org.asura.postgresql.support;

/**
 * 当前请求的租户上下文。
 *
 * <p>用 {@link ThreadLocal} 承载，由 {@code TenantFilter} 在请求进入时写入、请求结束时清除。
 * 异步线程、线程池、{@code @Async} 里拿不到，需要手动透传（生产项目里通常配合
 * TaskDecorator 或直接把租户放进方法参数）。</p>
 */
public final class TenantContext {

    private static final ThreadLocal<String> HOLDER = new ThreadLocal<>();

    private TenantContext() {
    }

    public static void set(String tenantId) {
        HOLDER.set(tenantId);
    }

    public static String get() {
        return HOLDER.get();
    }

    /** 取不到就抛异常，避免在"没有租户"的情况下查出别人的数据。 */
    public static String require() {
        String tenantId = HOLDER.get();
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalStateException("租户上下文缺失：请在请求头 X-Tenant-Id 中指定租户");
        }
        return tenantId;
    }

    public static void clear() {
        HOLDER.remove();
    }
}