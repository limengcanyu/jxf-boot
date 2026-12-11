package org.asura.skywalking.support;

import org.apache.skywalking.apm.toolkit.trace.TraceContext;
import org.slf4j.MDC;

/**
 * traceId 的唯一读取出口，并且能区分"三种没拿到 trace 的原因"。
 *
 * <p>实测（本机 Java 25 + agent 9.8.0）三种状态下的原始返回值：
 * <table border="1">
 *   <caption>toolkit 返回值</caption>
 *   <tr><th>状态</th><th>{@code TraceContext.traceId()}</th><th>{@code spanId()}</th></tr>
 *   <tr><td>没挂 agent</td><td>{@code ""}（空串，不是 null）</td><td>-1</td></tr>
 *   <tr><td>挂了 agent，但请求没被埋点</td><td>{@code "Ignored_Trace"}</td><td>-1</td></tr>
 *   <tr><td>正常在链路里</td><td>"xxxx.xxxx.0.1"</td><td>0,1,2...</td></tr>
 * </table>
 *
 * <p>三者必须分开：直接把 {@code ""} 拼进响应头，客户端收到的是空值；把
 * {@code "Ignored_Trace"} 拼进去，看起来"有 traceId"，实际上这个 id 在 UI 里搜不到任何东西。
 * 排查"为什么链路上看不到"时，这两种情况的处理方向完全不同——前者查启动参数，
 * 后者查 agent 版本有没有适配你的框架。
 */
public final class TraceIds {

    /** 对外统一的"没有 trace"占位符 */
    public static final String NO_TRACE = "N/A";

    /** agent 在、但当前线程没有 active span 时，toolkit 返回的内部占位符 */
    static final String IGNORED = "Ignored_Trace";

    /** MDC 里 traceId 的键，logback 的 {@code %X{tid}} 读的就是它 */
    public static final String MDC_KEY = "tid";

    /** 链路状态 */
    public enum Status {
        /** 没挂 agent：toolkit 是 no-op 实现，所有埋点方法都不做任何事 */
        AGENT_MISSING,
        /** agent 在，但这次调用没被埋点——通常是 agent 版本未适配当前框架 */
        NOT_INSTRUMENTED,
        /** 正常，拿到了真实 traceId */
        TRACED
    }

    private TraceIds() {
    }

    /** 当前状态 */
    public static Status status() {
        String raw = TraceContext.traceId();
        if (raw == null || raw.isBlank() || NO_TRACE.equals(raw)) {
            return Status.AGENT_MISSING;
        }
        if (IGNORED.equals(raw)) {
            return Status.NOT_INSTRUMENTED;
        }
        return Status.TRACED;
    }

    /** 当前 traceId；只要不是真实的，统一返回 {@link #NO_TRACE} */
    public static String current() {
        if (status() == Status.TRACED) {
            return TraceContext.traceId();
        }
        // 退一步看 MDC：agent 的 logback layout 会把 tid 写进 MDC，
        // 但无 agent 时 MDC 也是空的，这里只是把两条路都覆盖掉
        String fromMdc = MDC.get(MDC_KEY);
        if (fromMdc != null && !fromMdc.isBlank() && !NO_TRACE.equals(fromMdc) && !IGNORED.equals(fromMdc)) {
            return fromMdc;
        }
        return NO_TRACE;
    }

    /** 是否拿到了真实 traceId */
    public static boolean tracing() {
        return status() == Status.TRACED;
    }

    /** 当前 spanId；不在链路里时为 -1 */
    public static int spanId() {
        try {
            return TraceContext.spanId();
        } catch (RuntimeException e) {
            return -1;
        }
    }
}
