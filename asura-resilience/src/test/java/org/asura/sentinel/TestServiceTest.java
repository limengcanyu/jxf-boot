package org.asura.sentinel;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import org.asura.exception.RateLimitedException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Sentinel 示例服务。
 *
 * <p>{@code @SentinelResource} 的注解要生效需要 Sentinel 的 AOP 代理，这里不启容器，
 * 只钉返回值契约：正常走原方法，被限流后走 blockHandler，都必须在结果里带上资源名与线程信息，
 * 不然这个 demo 页面就没法直观看出"是哪条链路被拦了"。
 */
class TestServiceTest {

    private final TestService service = new TestService();

    @Test
    @DisplayName("正常调用：前缀是 Hello 并带上入参")
    void sayHelloReturnsGreeting() {
        String result = service.sayHello("rock");

        assertThat(result).startsWith("Hello, rock").contains("currentThread id");
    }

    @Test
    @DisplayName("被限流：blockHandler 抛 RateLimitedException，不能温柔地返回 200")
    void blockHandlerThrowsRateLimitedInsteadOfReturning200() {
        // 原来这里是 return "系统繁忙，请稍后再试！"：注解方式下控制器照常 200，
        // 调用方、网关、埋点都当成成功，被拦下的流量在监控里完全看不见。
        assertThatThrownBy(() -> service.sayHelloBlockHandler("rock", null))
                .isInstanceOf(RateLimitedException.class)
                .hasMessageContaining("sayHello");
    }

    @Test
    @DisplayName("fallback 是降级返回（业务可继续），与限流拒绝走不同路径")
    void fallbackMatchesBlockHandlerStyle() {
        String fallback = service.sayHelloFallback("rock", new RuntimeException("x"));

        assertThat(fallback).startsWith("系统繁忙，请稍后再试！");
    }
}