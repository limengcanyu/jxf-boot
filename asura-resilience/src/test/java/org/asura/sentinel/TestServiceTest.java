package org.asura.sentinel;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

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
    @DisplayName("被限流：blockHandler 返回统一繁忙提示，同样带线程信息")
    void blockHandlerReturnsBusyMessage() {
        String result = service.sayHelloBlockHandler("rock", null);

        assertThat(result).startsWith("系统繁忙，请稍后再试！").contains("currentThread");
    }

    @Test
    @DisplayName("fallback 与 blockHandler 文案一致，前端不用区分两条路径")
    void fallbackMatchesBlockHandlerStyle() {
        String fallback = service.sayHelloFallback("rock", new RuntimeException("x"));

        assertThat(fallback).startsWith("系统繁忙，请稍后再试！");
    }
}