package org.asura.async.domain;

/**
 * 物流状态。下游超时降级时用 {@link #unavailable(String)} 占位，不让一个慢下游拖垮整个页面。
 */
public record ShippingStatus(String orderNo, String status, boolean degraded,
                             String tenantSeen, String workerThread) {

    public static ShippingStatus unavailable(String orderNo, String tenantSeen) {
        // tenantSeen 由调用方在请求线程里先取好传进来：降级体跑在超时调度线程上，
        // 那里没有 TTL 上下文，直接 TenantContext.get() 只会拿到 null
        return new ShippingStatus(orderNo, "暂不可用", true, tenantSeen, null);
    }
}
