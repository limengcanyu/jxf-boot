package org.asura.resilience4j.controller;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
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
    @DisplayName("带 fallback 的接口默认成功：成败由参数决定，不再掷骰子")
    void withFallbackSucceedsByDefault() throws Exception {
        assertThat(controller.circuitBreakerWithFallbackMethod(false)).isEqualTo("正常结果");
    }

    @Test
    @DisplayName("?fail=true 稳定失败：随机成功/失败那条路已经去掉了")
    void withFallbackFailsOnDemand() {
        assertThatThrownBy(() -> controller.circuitBreakerWithFallbackMethod(true))
                .isInstanceOf(Exception.class)
                .hasMessageContaining("服务异常2");
    }

    @Test
    @DisplayName("fallback 读的是 backendB 的真实指标，不是名字写错后现造的幽灵实例")
    void fallbackReadsTheRealCircuitBreaker() {
        CircuitBreaker breaker = mock(CircuitBreaker.class);
        CircuitBreaker.Metrics metrics = mock(CircuitBreaker.Metrics.class);
        when(registry.circuitBreaker("backendB")).thenReturn(breaker);
        when(breaker.getMetrics()).thenReturn(metrics);
        when(breaker.getState()).thenReturn(CircuitBreaker.State.OPEN);
        when(metrics.getFailureRate()).thenReturn(80f);

        String result = ReflectionTestUtils.invokeMethod(
                controller, "circuitBreakerFallBack", true, mock(CallNotPermittedException.class));

        assertThat(result).isEqualTo("熔断结果");
        // 名字必须与注解里的实例名一致；写错不会抛异常，只会静默造一个新实例，所以只能这样钉住
        verify(registry).circuitBreaker("backendB");
    }
}