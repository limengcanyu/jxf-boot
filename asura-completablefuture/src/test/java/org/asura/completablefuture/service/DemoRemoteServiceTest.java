package org.asura.completablefuture.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * 模拟下游的中断处理。
 *
 * <p>这段 catch 不是"防御性代码"：调用方（编排层）超时就会 cancel 并中断任务线程，
 * 如果这里把 InterruptedException 吞掉、或者不回填中断标记，上游看到的会是"任务正常结束"，
 * 超时语义就断了——线程池回收时也拿不到任何被中断的证据。</p>
 */
@Timeout(10)
class DemoRemoteServiceTest {

    private final DemoRemoteService service = new DemoRemoteService();

    @Test
    @DisplayName("正常调用返回数据")
    void returnsData() {
        assertThat(service.queryProduct(1L).name()).isEqualTo("示例商品-1");
        assertThat(service.queryStock(1L).available()).isEqualTo(25);
        assertThat(service.queryReviews(1L)).hasSize(2);
    }

    @Test
    @DisplayName("三个下游的模拟延迟各有长短：删掉任何一处 sleep，演示里「并行比串行快」就失真")
    void eachDownstreamKeepsItsOwnLatency() {
        // 单侧断言：只要求"至少睡了这么久"，多一点无所谓（抗调度抖动）
        assertThat(elapsedMillis(() -> service.queryProduct(1L))).isGreaterThanOrEqualTo(70L);
        assertThat(elapsedMillis(() -> service.queryStock(1L))).isGreaterThanOrEqualTo(90L);
        assertThat(elapsedMillis(() -> service.queryReviews(1L))).isGreaterThanOrEqualTo(50L);
    }

    @Test
    @DisplayName("被中断时转成 IllegalStateException（带原因），并回填中断标记")
    void wrapsInterruption() throws InterruptedException {
        AtomicReference<Throwable> thrown = new AtomicReference<>();
        AtomicReference<Boolean> interruptFlag = new AtomicReference<>();

        Thread worker = new Thread(() -> {
            try {
                service.queryProduct(1L);
            } catch (Throwable error) {
                interruptFlag.set(Thread.currentThread().isInterrupted());
                thrown.set(error);
            }
        });
        worker.start();
        Thread.sleep(20);
        worker.interrupt();
        worker.join(2_000);

        assertThat(thrown.get())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("下游调用被中断")
                .hasCauseInstanceOf(InterruptedException.class);
        assertThat(interruptFlag.get()).as("中断标记必须回填，不能吞掉").isTrue();
    }
    private static long elapsedMillis(Runnable call) {
        long start = System.nanoTime();
        call.run();
        return java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }
}
