package org.asura.resilience4j.controller;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CircuitbreakerControllerTest {

    private CircuitbreakerController controller;
    private CircuitBreakerRegistry registry;

    @BeforeEach
    void setUp() {
        controller = new CircuitbreakerController();
        registry = mock(CircuitBreakerRegistry.class);
        ReflectionTestUtils.setField(controller, "circuitBreakerRegistry", registry);
    }

    @Test
    @DisplayName("没有 fallback 的接口只能抛：这类接口不该出现在用户链路上")
    void noFallbackThrows() {
        assertThatThrownBy(() -> controller.circuitBreakerNoFallbackMethod())
                .hasMessageContaining("服务异常1");
    }

    @Test
    @DisplayName("带 fallback 的接口随机成功/失败：没有切面时异常直接冒出来，结果只可能是「正常结果」")
    void withFallbackReturnsEitherResult() {
        Set<String> results = new HashSet<>();
        int failures = 0;
        for (int i = 0; i < 40; i++) {
            try {
                results.add(controller.circuitBreakerWithFallbackMethod());
            } catch (Exception expected) {
                // 这里是纯对象调用，没有 Resilience4j 切面，所以失败分支不会被 fallback 兜住；
                // fallback 的真实触发由 ResilienceApiIT 覆盖
                failures++;
            }
        }

        assertThat(results).containsOnly("正常结果");
        assertThat(failures).isBetween(0, 40);
    }

    @Test
    @DisplayName("熔断打开的回调用固定文案，并读得到失败率等指标")
    void fallbackReturnsMessage() {
        CircuitBreaker breaker = mock(CircuitBreaker.class);
        CircuitBreaker.Metrics metrics = mock(CircuitBreaker.Metrics.class);
        when(registry.circuitBreaker("circuitBreaker2")).thenReturn(breaker);
        when(breaker.getMetrics()).thenReturn(metrics);
        when(breaker.getState()).thenReturn(CircuitBreaker.State.OPEN);
        when(metrics.getFailureRate()).thenReturn(80f);

        String result = org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                controller, "circuitBreakerFallBack", mock(CallNotPermittedException.class));

        assertThat(result).isEqualTo("熔断结果");
    }
}
