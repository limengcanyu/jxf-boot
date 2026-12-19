package org.asura.mybatisplus.druid.multi.datasource.datasource;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Supplier;

/**
 * 当前线程要用的库。用栈而不是单值：嵌套调用时内层切换不会污染外层。
 */
public final class DataSourceContext {

    private static final ThreadLocal<Deque<Database>> HOLDER = ThreadLocal.withInitial(ArrayDeque::new);

    private DataSourceContext() {
    }

    public static void push(Database database) {
        HOLDER.get().push(database);
    }

    public static void poll() {
        Deque<Database> stack = HOLDER.get();
        if (!stack.isEmpty()) {
            stack.pop();
        }
        if (stack.isEmpty()) {
            HOLDER.remove();
        }
    }

    /**
     * @return 当前库；没有设置过返回 {@code null}，由 RoutingDataSource 落到默认库
     */
    public static Database current() {
        Deque<Database> stack = HOLDER.get();
        return stack.peek();
    }

    public static void clear() {
        HOLDER.remove();
    }

    /**
     * 在指定库上执行一段逻辑，结束后恢复原库。
     */
    public static <T> T callWith(Database database, Supplier<T> action) {
        push(database);
        try {
            return action.get();
        } finally {
            poll();
        }
    }

    public static void runWith(Database database, Runnable action) {
        callWith(database, () -> {
            action.run();
            return null;
        });
    }
}
