package org.asura.guava;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.util.concurrent.RateLimiter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 控制器里两种限流写法。
 *
 * <p>手写 {@code RateLimiter} 这一路最容易出问题的地方是"拒绝分支根本没被执行过"——
 * 正常流量下永远返回成功，降级文案写错了也没人知道。所以显式把桶换成一个几乎不产令牌的
 * 实例再断言降级，而不是靠"连着打几次总会打空"：速率 2 个/秒、最多等 500ms 时，
 * 恰好每次都能等到令牌（再生周期就是 500ms），连打十几次也进不去拒绝分支。</p>
 */
class GuavaLimiterControllerTest {

    @Test
    @DisplayName("手写限流：首个请求放行")
    void manualAllowsFirstRequest() {
        assertThat(new GuavaLimiterController().manual()).isEqualTo("请求成功");
    }

    @Test
    @DisplayName("手写限流：桶干涸时抛 RateLimitExceededException，不能返回 200 + 友好文案")
    void manualThrowsWhenExhausted() {
        GuavaLimiterController controller = new GuavaLimiterController();
        // 0.0001 个/秒：500ms 内绝无可能等到令牌。
        // 先空取一次——Guava 的 SmoothBursty 对「第一个请求」直接放行（nextFreeTicketMicros 还是 now），
        // 不先把这颗白给的令牌用掉，setField 之后第一次调用照样会成功。
        RateLimiter starved = RateLimiter.create(0.0001);
        assertThat(starved.tryAcquire()).isTrue();
        ReflectionTestUtils.setField(controller, "manualLimiter", starved);

        // 原来是 return "当前排队人数较多，请稍后再试！"（HTTP 200）：
        // 同一个模块里两条限流链路对"被拒"给出相反语义，网关和埋点都记成成功
        assertThatThrownBy(controller::manual)
                .isInstanceOf(RateLimitExceededException.class)
                .hasMessageContaining("当前排队人数较多");
    }

    @Test
    @DisplayName("注解限流的方法本身不含限流逻辑，放行时直接返回 ok")
    void annotatedMethodsJustReturnOk() {
        GuavaLimiterController controller = new GuavaLimiterController();

        // 限流由切面在外面做，方法体只负责业务；两处 msg 不同，走的是不同 key
        assertThat(controller.annotated()).isEqualTo("ok");
        assertThat(controller.customMessage()).isEqualTo("ok");
    }
}