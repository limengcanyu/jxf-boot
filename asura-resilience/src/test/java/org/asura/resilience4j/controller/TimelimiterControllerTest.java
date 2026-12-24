package org.asura.resilience4j.controller;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 异步超时器：正常分支返回一个会睡 3 秒的 future（这里只看它被返回，不等结果，
 * 否则单测要多等 3 秒）；fallback 分支必须立刻给出结果。
 *
 * <p>任务跑在专用线程池上（不再借用 {@code ForkJoinPool.commonPool()}），
 * 所以"池被 shutdownNow 打断"这条路径终于能被测到——原来它是业务上不可达的死代码。
 */
class TimelimiterControllerTest {

    private TimelimiterController controller;
    private ExecutorService executor;
    /** 线程工厂建出来的第一个工作线程，用来验证"打断后有没有把中断标记还回去" */
    private final AtomicReference<Thread> worker = new AtomicReference<>();

    @BeforeEach
    void setUp() {
        controller = new TimelimiterController();
        executor = Executors.newFixedThreadPool(2, runnable -> {
            Thread thread = new Thread(runnable, "timelimiter-test");
            worker.compareAndSet(null, thread);
            thread.setDaemon(true);
            return thread;
        });
        ReflectionTestUtils.setField(controller, "executor", executor);
    }

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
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
        assertThat(controller.backendB().get(5, TimeUnit.SECONDS))
                .isEqualTo("异步超时器 正常结果");
    }

    @Test
    @DisplayName("调用方取消只是标记结果，后台线程照样跑完——cancel 不负责中断")
    void cancelOnlyMarksResult() throws Exception {
        CompletableFuture<String> future = controller.backendB();
        Thread.sleep(100);          // 让任务真正进入 sleep(3)
        assertThat(future.cancel(true)).isTrue();

        assertThat(future).isCancelled();
        // CompletableFuture.cancel(true) 并不会 interrupt 供给线程，所以正常取消走不到
        // InterruptedException 分支；真正会走到的只有"池被关掉"（见下一个用例）
        Thread.sleep(100);
    }

    @Test
    @DisplayName("池被 shutdownNow：任务被打断后转成 RuntimeException，future 以异常结束而不是永远挂着")
    void shutdownInterruptsTheRunningTask() throws Exception {
        CompletableFuture<String> future = controller.backendB();
        Thread.sleep(100);          // 等它进入 sleep(3)

        executor.shutdownNow();     // 中断工作线程

        assertThatThrownBy(() -> future.get(2, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .hasCauseInstanceOf(RuntimeException.class);

        assertThat(worker.get()).isNotNull();
        assertThat(worker.get().isInterrupted())
                .as("catch 里必须恢复中断标记：不恢复的话上层只能看到一层 RuntimeException，看不出这次是被打断的")
                .isTrue();
    }

    @Test
    @DisplayName("超时回调立刻返回文案，不再往池里排一次队")
    void fallbackCompletesImmediately() {
        @SuppressWarnings("unchecked")
        var future = (CompletableFuture<String>) ReflectionTestUtils.invokeMethod(
                controller, "timelimiterFallBack", new RuntimeException("timeout"));

        assertThat(future).isDone();
        assertThat(future.join()).isEqualTo("异步超时器 回调结果");
    }
}