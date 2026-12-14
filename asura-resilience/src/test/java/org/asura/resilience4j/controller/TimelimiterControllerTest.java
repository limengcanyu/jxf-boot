package org.asura.resilience4j.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 异步超时器：正常分支返回一个会睡 3 秒的 future（这里只看它被返回，不等结果，
 * 否则单测要多等 3 秒）；fallback 分支必须立刻给出结果。
 */
class TimelimiterControllerTest {

    private TimelimiterController controller;

    @BeforeEach
    void setUp() {
        controller = new TimelimiterController();
    }

    @Test
    @DisplayName("正常分支返回 future，不阻塞调用线程")
    void backendReturnsFuture() throws Exception {
        var future = controller.backendB();

        assertThat(future).isNotNull();
        assertThat(future.isDone()).isFalse();
    }

    @Test
    @DisplayName("正常分支睡满 3 秒后给出结果——本模块唯一需要真等的用例")
    void backendEventuallyReturnsResult() throws Exception {
        assertThat(controller.backendB().get(5, java.util.concurrent.TimeUnit.SECONDS))
                .isEqualTo("异步超时器 正常结果");
    }

    @Test
    @DisplayName("调用方取消只是标记结果，后台线程照样跑完——cancel 不负责中断")
    void cancelOnlyMarksResult() throws Exception {
        CompletableFuture<String> future = controller.backendB();
        Thread.sleep(100);          // 让 supplyAsync 真正进入 sleep(3)
        assertThat(future.cancel(true)).isTrue();

        assertThat(future).isCancelled();
        // CompletableFuture.cancel(true) 并不会 interrupt 供给线程，所以
        // backendB() 里的 InterruptedException 分支在业务路径上不可达，
        // 只有 JVM 强制中断线程时才会走到，不列入 100% 覆盖目标。
        Thread.sleep(100);
    }

    @Test
    @DisplayName("超时回调立刻返回文案，不让调用方再等一次")
    void fallbackCompletesImmediately() {
        @SuppressWarnings("unchecked")
        var future = (java.util.concurrent.CompletableFuture<String>)
                org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                        controller, "timelimiterFallBack", new RuntimeException("timeout"));

        assertThat(future.join()).isEqualTo("异步超时器 回调结果");
    }
}
