package org.asura.async.support;

import com.alibaba.ttl.TransmittableThreadLocal;

/**
 * 请求级上下文（多租户 ID）。
 * <p>
 * 用 {@link TransmittableThreadLocal} 记住值，但<b>它自己不会自动跨线程池传递</b>：
 * 线程池里的线程会被复用，ThreadLocal 不会跟着任务走。真正生效靠
 * {@link TenantTaskDecorator} 在提交任务时用 {@code TtlRunnable} 捕获快照。
 * <p>
 * 用完必须 {@link #clear()}，否则线程复用时会串租户——这是最典型的数据越权来源。
 */
public final class TenantContext {

    private static final TransmittableThreadLocal<String> TENANT = new TransmittableThreadLocal<>();

    private TenantContext() {
    }

    public static void set(String tenantId) {
        TENANT.set(tenantId);
    }

    public static String get() {
        return TENANT.get();
    }

    public static void clear() {
        TENANT.remove();
    }
}