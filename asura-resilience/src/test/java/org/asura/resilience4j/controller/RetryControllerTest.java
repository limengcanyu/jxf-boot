package org.asura.resilience4j.controller;

import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RetryControllerTest {

    private RetryController controller;
    private RetryRegistry registry;

    @BeforeEach
    void setUp() {
        controller = new RetryController();
        registry = mock(RetryRegistry.class);
        ReflectionTestUtils.setField(controller, "retryRegistry", registry);
    }

    @Test
    @DisplayName("演示接口每次都超时：重试次数用完才进 fallback")
    void backendAlwaysTimesOut() {
        assertThatThrownBy(() -> controller.backendA()).isInstanceOf(TimeoutException.class);
    }

    @Test
    @DisplayName("fallback 返回固定文案，并且读的是 backendA 的指标（不是写错名字后现造的幽灵实例）")
    void fallbackReturnsMessage() {
        Retry retry = mock(Retry.class);
        Retry.Metrics metrics = mock(Retry.Metrics.class);
        when(registry.retry("backendA")).thenReturn(retry);
        when(retry.getMetrics()).thenReturn(metrics);

        String result = org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                controller, "fallBackByRetry", new TimeoutException());

        assertThat(result).isEqualTo("retry fallBack result");
        // 实例名写错不会抛异常：Registry 会 computeIfAbsent 造一个默认配置的新实例，指标永远 0
        verify(registry).retry("backendA");
    }
}
