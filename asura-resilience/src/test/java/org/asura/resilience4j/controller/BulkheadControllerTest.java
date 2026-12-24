package org.asura.resilience4j.controller;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 舱壁：并发满了走 fallback。fallback 只返回一句提示，不要再抛异常。
 */
class BulkheadControllerTest {

    private BulkheadController controller;
    private BulkheadRegistry registry;

    @BeforeEach
    void setUp() {
        controller = new BulkheadController();
        registry = mock(BulkheadRegistry.class);
        ReflectionTestUtils.setField(controller, "bulkheadRegistry", registry);
    }

    @Test
    @DisplayName("正常路径返回 result")
    void normalPathReturnsResult() throws Exception {
        assertThat(controller.bulkhead()).isEqualTo("result");
    }

    @Test
    @DisplayName("bulkhead 慢接口真的会占住调用线程：睡眠被删掉时舱壁永远压不满，并发保护就失去演示意义")
    void bulkheadHoldsCallerForSimulatedWork() throws Exception {
        long begin = System.nanoTime();
        String result = controller.bulkhead();
        long elapsedMillis = (System.nanoTime() - begin) / 1_000_000;

        assertThat(result).isEqualTo("result");
        assertThat(elapsedMillis)
                .as("只断下界：配 500ms 就要求至少 400ms，反方向断上界才会在 CI 上抖")
                .isGreaterThanOrEqualTo(400);
    }

    @Test
    @DisplayName("舱壁满时返回降级文案，并读得到当前并发指标")
    void fallbackReturnsMessage() {
        Bulkhead bulkhead = mock(Bulkhead.class);
        Bulkhead.Metrics metrics = mock(Bulkhead.Metrics.class);
        when(registry.bulkhead("bulkheadA")).thenReturn(bulkhead);
        when(bulkhead.getMetrics()).thenReturn(metrics);
        when(metrics.getAvailableConcurrentCalls()).thenReturn(0);
        when(metrics.getMaxAllowedConcurrentCalls()).thenReturn(2);

        // fallback 是 private，生产里由 Resilience4j 切面反射调用；这里同样用反射
        String result = org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                controller, "fallBackByBulkhead", mock(BulkheadFullException.class));

        assertThat(result).isEqualTo("bulkhead fallBack result");
    }
}
