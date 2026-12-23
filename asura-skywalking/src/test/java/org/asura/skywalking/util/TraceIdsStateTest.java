package org.asura.skywalking.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mockStatic;

import org.apache.skywalking.apm.toolkit.trace.TraceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.slf4j.MDC;

/**
 * 链路状态的三态判定与 MDC 兜底。
 *
 * <p>真实环境里三种状态的原始返回值都不一样（空串 / {@code Ignored_Trace} / 真实 id），
 * 但 surefire 里没挂 agent，只会走到第一种。这里用 {@link MockedStatic} 把另外两种造出来——
 * 这不是"为了覆盖率"，而是因为这两种状态恰恰是最容易被当成"链路是通的"的情况：
 * 把 {@code Ignored_Trace} 当 traceId 发给前端，用户报出来的 ID 在 SkyWalking UI 里搜不到任何东西。
 */
class TraceIdsStateTest {

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    @DisplayName("agent 返回 Ignored_Trace：状态是 NOT_INSTRUMENTED，对外仍给 N/A")
    void ignoredTraceMeansNotInstrumented() {
        try (MockedStatic<TraceContext> context = mockStatic(TraceContext.class)) {
            context.when(TraceContext::traceId).thenReturn("Ignored_Trace");

            assertThat(TraceIds.status()).isEqualTo(TraceIds.Status.NOT_INSTRUMENTED);
            assertThat(TraceIds.tracing()).isFalse();
            // 内部占位符绝不能露给调用方
            assertThat(TraceIds.current()).isEqualTo(TraceIds.NO_TRACE);
        }
    }

    @Test
    @DisplayName("agent 返回真实 traceId：状态 TRACED，current() 原样返回")
    void realTraceIdMeansTraced() {
        try (MockedStatic<TraceContext> context = mockStatic(TraceContext.class)) {
            context.when(TraceContext::traceId).thenReturn("a1b2c3.4d5e6f.0.1");

            assertThat(TraceIds.status()).isEqualTo(TraceIds.Status.TRACED);
            assertThat(TraceIds.tracing()).isTrue();
            assertThat(TraceIds.current()).isEqualTo("a1b2c3.4d5e6f.0.1");
        }
    }

    @Test
    @DisplayName("agent 返回空白串或 null：一律算 AGENT_MISSING")
    void blankTraceIdMeansAgentMissing() {
        try (MockedStatic<TraceContext> context = mockStatic(TraceContext.class)) {
            context.when(TraceContext::traceId).thenReturn("   ");
            assertThat(TraceIds.status()).isEqualTo(TraceIds.Status.AGENT_MISSING);

            context.when(TraceContext::traceId).thenReturn(null);
            assertThat(TraceIds.status()).isEqualTo(TraceIds.Status.AGENT_MISSING);
        }
    }

    @Test
    @DisplayName("agent 直接返回占位符 N/A：也是 AGENT_MISSING，不能当成真实 traceId")
    void noTracePlaceholderMeansAgentMissing() {
        try (MockedStatic<TraceContext> context = mockStatic(TraceContext.class)) {
            context.when(TraceContext::traceId).thenReturn("N/A");

            assertThat(TraceIds.status()).isEqualTo(TraceIds.Status.AGENT_MISSING);
            assertThat(TraceIds.current()).isEqualTo(TraceIds.NO_TRACE);
        }
    }

    @Test
    @DisplayName("spanId 读取抛异常时降级为 -1，不把异常抛给业务")
    void spanIdFailureDegradesToMinusOne() {
        try (MockedStatic<TraceContext> context = mockStatic(TraceContext.class)) {
            context.when(TraceContext::spanId).thenThrow(new IllegalStateException("toolkit 未就绪"));

            assertThat(TraceIds.spanId()).isEqualTo(-1);
        }
    }

    @Test
    @DisplayName("拿不到真实 trace 时退一步看 MDC：agent 的 layout 会把 tid 写进去")
    void currentFallsBackToMdc() {
        MDC.put(TraceIds.MDC_KEY, "mdc-trace-1");

        assertThat(TraceIds.status()).isEqualTo(TraceIds.Status.AGENT_MISSING);
        assertThat(TraceIds.current()).isEqualTo("mdc-trace-1");
    }

    @Test
    @DisplayName("MDC 里是空串/N/A/Ignored_Trace 时仍然给 N/A，不把占位符当 traceId")
    void mdcPlaceholdersAreNotTraceIds() {
        for (String value : new String[]{"  ", TraceIds.NO_TRACE, "Ignored_Trace"}) {
            MDC.put(TraceIds.MDC_KEY, value);
            assertThat(TraceIds.current())
                    .as("MDC tid=%s", value)
                    .isEqualTo(TraceIds.NO_TRACE);
        }
    }
}