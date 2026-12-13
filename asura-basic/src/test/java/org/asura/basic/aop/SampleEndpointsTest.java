package org.asura.basic.aop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.asura.basic.dto.ApiResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 演示链路的两端：控制器只做委托，service 一个正常一个抛。
 *
 * <p>切面是否织入由 {@code AspectAdviceUnitTest} 与 {@code AspectOrderIT} 负责；
 * 这里保证"目标方法自己"的行为没有随切面改造被改坏。</p>
 */
class SampleEndpointsTest {

    private final SampleService sampleService = mock(SampleService.class);
    private final SampleController controller = new SampleController(sampleService);

    @Test
    @DisplayName("控制器把三个查询参数原样交给 service 的结果打包成 ApiResult，不再自己抛异常")
    void computeWrapsServiceResult() {
        when(sampleService.compute()).thenReturn("compute successfully");

        ApiResult<String> result = controller.compute("t1", "c1", "2020-01");

        assertThat(result.code()).isEqualTo(200);
        assertThat(result.data()).isEqualTo("compute successfully");
    }

    @Test
    @DisplayName("异常链路的控制器不吞异常：service 抛什么就往上抛什么（交给兜底处理器）")
    void computeErrorPropagates() {
        when(sampleService.computeAndFail()).thenThrow(new IllegalStateException("演示异常"));

        assertThatThrownBy(() -> controller.computeError("t1", "c1", "2020-01")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("异常链路的控制器本身没有额外逻辑：service 返回成功时照样打包成 200")
    void computeErrorWrapsWhenServiceSucceeds() {
        when(sampleService.computeAndFail()).thenReturn("ok");

        assertThat(controller.computeError("t1", "c1", "2020-01").data()).isEqualTo("ok");
    }

    @Test
    @DisplayName("实现类：正常返回固定文案，异常方法真的抛 IllegalStateException（不是通用 Exception）")
    void serviceImplementation() {
        SampleServiceImpl impl = new SampleServiceImpl();

        assertThat(impl.compute()).isEqualTo("compute successfully");
        assertThatThrownBy(impl::computeAndFail)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("AfterThrowing");
    }
}