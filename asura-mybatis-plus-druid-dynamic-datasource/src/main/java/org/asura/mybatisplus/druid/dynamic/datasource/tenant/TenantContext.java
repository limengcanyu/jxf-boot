package org.asura.mybatisplus.druid.dynamic.datasource.tenant;

import com.baomidou.dynamic.datasource.toolkit.DynamicDataSourceContextHolder;

import java.util.function.Supplier;

/**
 * 当前线程正在使用的租户库。
 * <p>
 * 直接委托给 dynamic-datasource 的 {@link DynamicDataSourceContextHolder}（它内部是栈），
 * 所以嵌套调用能正确回退；但**必须在 finally 里 poll**，线程池复用时会串库。
 */
public final class TenantContext {

    private TenantContext() {
    }

    public static void push(String key) {
        DynamicDataSourceContextHolder.push(key);
    }

    public static void poll() {
        DynamicDataSourceContextHolder.poll();
    }

    public static String current() {
        return DynamicDataSourceContextHolder.peek();
    }

    public static void clear() {
        DynamicDataSourceContextHolder.clear();
    }

    /**
     * 在指定租户库上执行一段逻辑，结束后恢复到调用前的库。用于后台任务、管理接口等没有请求上下文的场景。
     */
    public static <T> T callWith(String key, Supplier<T> action) {
        push(key);
        try {
            return action.get();
        } finally {
            poll();
        }
    }

    public static void runWith(String key, Runnable action) {
        callWith(key, () -> {
            action.run();
            return null;
        });
    }
}
