package org.asura.completablefuture.service;

import org.asura.completablefuture.exception.AsyncTaskException;
import org.asura.completablefuture.exception.AsyncTimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 编排语义：超时、失败传播、取消、顺序保持。
 */
@Timeout(10)
class AsyncOrchestratorTest {

    private ExecutorService executor;
    private AsyncOrchestrator orchestrator;

    @BeforeEach
    void setUp() {
        executor = Executors.newVirtualThreadPerTaskExecutor();
        orchestrator = new AsyncOrchestrator(executor);
    }

    @AfterEach
    void tearDown() {
        executor.close();
    }

    @Test
    @DisplayName("单任务正常返回")
    void callReturnsValue() {
        assertThat(orchestrator.call(() -> "ok", Duration.ofSeconds(1))).isEqualTo("ok");
    }

    @Test
    @DisplayName("任务失败时抛 AsyncTaskException 并保留原始 cause")
    void callPropagatesFailure() {
        assertThatThrownBy(() -> orchestrator.call(() -> {
            throw new IllegalStateException("下游 500");
        }, Duration.ofSeconds(1)))
                .isInstanceOf(AsyncTaskException.class)
                .hasMessageContaining("下游 500")
                .hasCauseInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("超时抛 AsyncTimeoutException，并中断任务线程")
    void callTimesOutAndInterrupts() throws InterruptedException {
        AtomicBoolean interrupted = new AtomicBoolean(false);
        CountDownLatch interruptedLatch = new CountDownLatch(1);

        assertThatThrownBy(() -> orchestrator.call(() -> {
            try {
                Thread.sleep(5_000);
            } catch (InterruptedException e) {
                interrupted.set(true);
                interruptedLatch.countDown();
                Thread.currentThread().interrupt();
            }
            return "never";
        }, Duration.ofMillis(50)))
                .isInstanceOf(AsyncTimeoutException.class);

        assertThat(interruptedLatch.await(2, TimeUnit.SECONDS)).as("超时后任务应收到中断").isTrue();
        assertThat(interrupted).isTrue();
    }

    @Test
    @DisplayName("并行结果按提交顺序返回，与完成先后无关")
    void parallelPreservesOrder() {
        List<Supplier<String>> tasks = List.of(
                () -> { sleep(80); return "first"; },
                () -> { sleep(10); return "second"; },
                () -> { sleep(40); return "third"; });

        assertThat(orchestrator.parallel(tasks, Duration.ofSeconds(2)))
                .containsExactly("first", "second", "third");
    }

    @Test
    @DisplayName("并行中任一任务失败，整体抛异常")
    void parallelFailsFastOnError() {
        List<Supplier<String>> tasks = List.of(
                () -> { sleep(2_000); return "slow"; },
                () -> { throw new IllegalArgumentException("库存服务不可用"); });

        assertThatThrownBy(() -> orchestrator.parallel(tasks, Duration.ofSeconds(3)))
                .isInstanceOf(AsyncTaskException.class)
                .hasMessageContaining("库存服务不可用")
                .hasCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("并行整体超时会取消所有任务")
    void parallelTimesOut() {
        List<Supplier<String>> tasks = List.of(
                () -> { sleep(2_000); return "a"; },
                () -> { sleep(2_000); return "b"; });

        assertThatThrownBy(() -> orchestrator.parallel(tasks, Duration.ofMillis(80)))
                .isInstanceOf(AsyncTimeoutException.class);
    }

    @Test
    @DisplayName("anyOf 返回最快成功的那个")
    void anyOfReturnsFastestSuccess() {
        List<Supplier<String>> tasks = List.of(
                () -> { sleep(500); return "slow"; },
                () -> { sleep(20); return "fast"; });

        assertThat(orchestrator.anyOf(tasks, Duration.ofSeconds(2))).isEqualTo("fast");
    }

    @Test
    @DisplayName("anyOf 不会把'先失败'当成结果，仍等成功的那一个")
    void anyOfSkipsFailure() {
        List<Supplier<String>> tasks = List.of(
                () -> { throw new IllegalStateException("主通道超时"); },
                () -> { sleep(50); return "备用通道"; });

        assertThat(orchestrator.anyOf(tasks, Duration.ofSeconds(2))).isEqualTo("备用通道");
    }

    @Test
    @DisplayName("anyOf 全部失败时抛异常")
    void anyOfAllFail() {
        List<Supplier<String>> tasks = List.of(
                () -> { throw new IllegalStateException("A 挂了"); },
                () -> { throw new IllegalStateException("B 挂了"); });

        assertThatThrownBy(() -> orchestrator.anyOf(tasks, Duration.ofSeconds(2)))
                .isInstanceOf(AsyncTaskException.class)
                .hasMessageContaining("所有任务均失败");
    }

    @Test
    @DisplayName("串行任务能拿到前一步结果")
    void serialChainsResult() {
        Integer result = orchestrator.serial(() -> 10, value -> value * 2, Duration.ofSeconds(1));

        assertThat(result).isEqualTo(20);
    }

    private void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    @DisplayName("空任务列表直接拒绝，不是等到超时再抛")
    void anyOfRejectsEmptyList() {
        assertThatThrownBy(() -> orchestrator.anyOf(List.of(), Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("任务列表不能为空");
    }

    @Test
    @DisplayName("等待并行结果时被中断：取消任务、抛 AsyncTaskException、回填中断标记")
    void parallelRethrowsInterruption() throws InterruptedException {
        AtomicReference<Throwable> thrown = new AtomicReference<>();
        Thread worker = new Thread(() -> {
            try {
                orchestrator.parallel(List.of(() -> { sleep(3_000); return "a"; }),
                        Duration.ofSeconds(5));
            } catch (Throwable error) {
                thrown.set(error);
            }
        });
        worker.start();
        Thread.sleep(100);
        worker.interrupt();
        worker.join(3_000);

        // 被中断和超时是两个语义：前者要恢复中断标记，让上层知道"是有人要我停"，而不是"下游慢"
        assertThat(thrown.get())
                .isInstanceOf(AsyncTaskException.class)
                .hasMessageContaining("并行任务被中断")
                .hasCauseInstanceOf(InterruptedException.class);
    }

    @Test
    @DisplayName("单任务等待时被中断：同样取消并回填中断标记")
    void callRethrowsInterruption() throws InterruptedException {
        AtomicReference<Throwable> thrown = new AtomicReference<>();
        Thread worker = new Thread(() -> {
            try {
                orchestrator.call(() -> { sleep(3_000); return "a"; }, Duration.ofSeconds(5));
            } catch (Throwable error) {
                thrown.set(error);
            }
        });
        worker.start();
        Thread.sleep(100);
        worker.interrupt();
        worker.join(3_000);

        assertThat(thrown.get())
                .isInstanceOf(AsyncTaskException.class)
                .hasMessageContaining("call 被中断")
                .hasCauseInstanceOf(InterruptedException.class);
    }

    @Test
    @DisplayName("提交后、开跑前就被取消的任务：直接跳过，不调用业务代码")
    void cancelledBeforeStartNeverRunsTask() throws Exception {
        // 单线程执行器先被一个阻塞任务占住，第二个任务只能排队；取消排队中的任务才有意义
        ExecutorService single = Executors.newSingleThreadExecutor();
        try {
            CountDownLatch release = new CountDownLatch(1);
            single.execute(() -> await(release));
            AsyncOrchestrator singleThreaded = new AsyncOrchestrator(single);

            AtomicBoolean invoked = new AtomicBoolean(false);
            singleThreaded.supply(() -> { invoked.set(true); return "never"; }).cancel(true);

            release.countDown();
            // 提交一个标记任务并等它跑完，等价于"前一个排队任务已经被处理过"
            single.submit(() -> {}).get(2, TimeUnit.SECONDS);

            assertThat(invoked).as("已取消的任务不该再去调下游").isFalse();
        } finally {
            single.shutdownNow();
        }
    }

    @Test
    @DisplayName("两个都瞬间成功时，第二个结果不会覆盖先到的赢家")
    void anyOfCompletesWinnerOnlyOnce() {
        // 内联执行器让 supply 当场就把 future 置为完成态：注册回调时两个 future 都已完成，
        // 于是第二个回调必然走"winner 已有人选"的分支——这是唯一能确定性覆盖它的写法
        AsyncOrchestrator inline = new AsyncOrchestrator(new InlineExecutorService());
        List<Supplier<String>> instant = List.of(() -> "first", () -> "second");

        assertThat(inline.anyOf(instant, Duration.ofSeconds(1))).isEqualTo("first");
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** 当场执行任务的执行器：用来构造"回调注册时 future 已完成"的时序。 */
    private static final class InlineExecutorService extends AbstractExecutorService {

        @Override
        public void execute(Runnable command) {
            command.run();
        }

        @Override
        public void shutdown() {
        }

        @Override
        public List<Runnable> shutdownNow() {
            return List.of();
        }

        @Override
        public boolean isShutdown() {
            return false;
        }

        @Override
        public boolean isTerminated() {
            return false;
        }

        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit) {
            return true;
        }
    }
}
