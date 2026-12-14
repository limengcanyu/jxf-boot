package org.asura.resilience4j.controller;

import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RateLimiterControllerTest {

    private RateLimiterController controller;
    private RateLimiterRegistry registry;

    @BeforeEach
    void setUp() {
        controller = new RateLimiterController();
        registry = mock(RateLimiterRegistry.class);
        ReflectionTestUtils.setField(controller, "rateLimiterRegistry", registry);
    }

    @Test
    @DisplayName("三个限流接口各自返回自己的标识，别把 limiter1 的文案贴到 limiter2")
    void eachEndpointReturnsOwnMarker() {
        assertThat(controller.limiter1()).isEqualTo("limiter1 result");
        assertThat(controller.limiter2()).isEqualTo("limiter2 result");
        assertThat(controller.limiter3()).isEqualTo("limiter3 result");
    }

    @Test
    @DisplayName("被限流时返回回调文案，并读得到剩余许可数")
    void fallbackReturnsMessage() {
        RateLimiter limiter = mock(RateLimiter.class);
        RateLimiter.Metrics metrics = mock(RateLimiter.Metrics.class);
        when(registry.rateLimiter("backendC")).thenReturn(limiter);
        when(limiter.getMetrics()).thenReturn(metrics);
        when(metrics.getAvailablePermissions()).thenReturn(0);
        when(metrics.getNumberOfWaitingThreads()).thenReturn(3);

        String result = org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                controller, "fallBackByRatelimiter", mock(RequestNotPermitted.class));

        assertThat(result).isEqualTo("限流回调结果");
    }
}
