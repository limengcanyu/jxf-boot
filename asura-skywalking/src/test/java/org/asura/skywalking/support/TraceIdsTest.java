package org.asura.skywalking.support;

import org.apache.skywalking.apm.toolkit.trace.ActiveSpan;
import org.apache.skywalking.apm.toolkit.trace.SupplierWrapper;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * 链路状态读取。
 *
 * <p>这一组断言必须在"没挂 agent"的 surefire 里跑通——它钉住的正是**无 agent 时的降级行为**：
 * toolkit 全是 no-op，`traceId()` 返回空串而不是 null，`spanId()` 返回 -1。
 * 业务代码如果直接把它拼进字符串，就会得到 `null` / 空值。
 */
class TraceIdsTest {

    @Test
    @DisplayName("current() 永远不返回 null、空串或 agent 内部占位符")
    void currentIsNeverBlank() {
        String traceId = TraceIds.current();
        assertThat(traceId).isNotNull().isNotBlank();
        // Ignored_Trace 是 agent 内部值，露出去会让调用方以为链路是通的
        assertThat(traceId).isNotEqualTo("Ignored_Trace");
    }

    @Test
    @DisplayName("status() 与 current() 一致：只有 TRACED 才给真实 id")
    void statusMatchesCurrent() {
        TraceIds.Status status = TraceIds.status();
        assertThat(status).isNotNull();
        if (status == TraceIds.Status.TRACED) {
            assertThat(TraceIds.current()).isNotEqualTo(TraceIds.NO_TRACE);
            assertThat(TraceIds.tracing()).isTrue();
        } else {
            assertThat(TraceIds.current()).isEqualTo(TraceIds.NO_TRACE);
            assertThat(TraceIds.tracing()).isFalse();
        }
    }

    @Test
    @DisplayName("surefire 里没挂 agent：状态是 AGENT_MISSING，不是 NOT_INSTRUMENTED")
    void statusIsAgentMissingWithoutAgent() {
        // 挂了 agent 跑测试时这条跳过，而不是失败
        Assumptions.assumeTrue(TraceIds.status() == TraceIds.Status.AGENT_MISSING,
                "当前 JVM 挂了 SkyWalking agent，跳过无 agent 断言");
        assertThat(TraceIds.current()).isEqualTo("N/A");
        assertThat(TraceIds.spanId()).isEqualTo(-1);
    }

    @Test
    @DisplayName("无 agent 时埋点 API 全部安全退化为 no-op，不抛异常")
    void toolkitApisAreNoOpWithoutAgent() {
        assertThatCode(() -> {
            ActiveSpan.tag("biz.key", "value");
            ActiveSpan.error("something wrong");
            ActiveSpan.error(new IllegalStateException("x"));
            ActiveSpan.info("info");
            ActiveSpan.debug("debug");
            ActiveSpan.setOperationName("test/op");
            // SupplierWrapper 在没有 agent 时也要能正常返回值
            String value = new SupplierWrapper<>(() -> "ok").get();
            assertThat(value).isEqualTo("ok");
        }).doesNotThrowAnyException();
    }
}
