package org.asura.mybatis.plus.audit;

/**
 * 操作人上下文。
 * <p>
 * 必须由过滤器在 finally 里清理：线程池复用线程，不清理就会让下一个请求读到上一个人的身份。
 */
public final class OperatorContext {

    private static final ThreadLocal<Operator> CURRENT = new ThreadLocal<>();

    private OperatorContext() {
    }

    public static void set(Operator operator) {
        CURRENT.set(operator);
    }

    public static Operator current() {
        return CURRENT.get();
    }

    public static void clear() {
        CURRENT.remove();
    }
}
