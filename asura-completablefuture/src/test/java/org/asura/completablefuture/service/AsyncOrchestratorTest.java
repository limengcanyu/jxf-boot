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
    @DisplayName("并行整体超时会取消所有任务：只把 future 标成取消不算，任务线程必须真收到中断")
    void parallelTimesOut() throws InterruptedException {
        CountDownLatch interrupted = new CountDownLatch(2);
        List<Supplier<String>> tasks = List.of(
                () -> sleepUntilInterrupted(interrupted, "a"),
                () -> sleepUntilInterrupted(interrupted, "b"));

        assertThatThrownBy(() -> orchestrator.parallel(tasks, Duration.ofMillis(80)))
                .isInstanceOf(AsyncTimeoutException.class);

        assertThat(interrupted.await(2, TimeUnit.SECONDS))
                .as("超时后两个任务都必须被取消，否则它们会在虚拟线程里各自跑满 5 秒")
                .isTrue();
    }

    @Test
    @DisplayName("并行中一个失败要立刻失败并取消其余：不能陪跑最慢的那个下游")
    void parallelFailureCancelsTheRest() throws InterruptedException {
        CountDownLatch interrupted = new CountDownLatch(1);
        // 失败任务等慢任务真的跑起来再抛：否则 cancel 会落在"线程还没登记"的窗口里，
        // supply() 会把慢任务直接跳过（那是另一条正确路径），这条用例就观测不到 interrupt
        CountDownLatch slowRunning = new CountDownLatch(1);
        List<Supplier<String>> tasks = List.of(
                () -> {
                    slowRunning.countDown();
                    return sleepUntilInterrupted(interrupted, "慢任务");
                },
                () -> {
                    await(slowRunning);
                    throw new IllegalArgumentException("库存服务不可用");
                });

        assertThatThrownBy(() -> orchestrator.parallel(tasks, Duration.ofSeconds(10)))
                .isInstanceOf(AsyncTaskException.class)
                .hasMessageContaining("库存服务不可用");

        assertThat(interrupted.await(2, TimeUnit.SECONDS))
                .as("失败分支必须 cancelAll，否则慢任务会继续跑到自己结束")
                .isTrue();
    }

    @Test
    @DisplayName("超时按整体算：快任务先完成不能让 parallel 提前放行，慢任务该超时还得超时")
    void parallelTimeoutCoversAllTasksNotJustTheFirst() {
        List<Supplier<String>> tasks = List.of(
                () -> "fast",
                () -> { sleep(600); return "slow"; });

        assertThatThrownBy(() -> orchestrator.parallel(tasks, Duration.ofMillis(200)))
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
    @DisplayName("anyOf 拿到赢家后立刻取消其余任务：赢家自己不能被取消")
    void anyOfCancelsLosersOnceWinnerArrives() throws InterruptedException {
        CountDownLatch loserInterrupted = new CountDownLatch(1);
        List<Supplier<String>> tasks = List.of(
                () -> { sleep(20); return "fast"; },
                () -> sleepUntilInterrupted(loserInterrupted, "慢通道"));

        assertThat(orchestrator.anyOf(tasks, Duration.ofSeconds(3))).isEqualTo("fast");

        assertThat(loserInterrupted.await(2, TimeUnit.SECONDS))
                .as("赢家产生后，没跑完的候选必须被取消")
                .isTrue();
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
    @DisplayName("anyOf 超时后，没跑完的候选任务会被取消并收到中断")
    void anyOfCancelsLosersOnTimeout() throws InterruptedException {
        CountDownLatch interruptedLatch = new CountDownLatch(1);
        CountDownLatch started = new CountDownLatch(1);
        List<Supplier<String>> tasks = List.of(
                () -> {
                    started.countDown();
                    return sleepUntilInterrupted(interruptedLatch, "慢通道 A");
                },
                () -> sleepUntilInterrupted(new CountDownLatch(1), "慢通道 B"));

        assertThatThrownBy(() -> orchestrator.anyOf(tasks, Duration.ofMillis(80)))
                .isInstanceOf(AsyncTimeoutException.class);

        assertThat(started.await(2, TimeUnit.SECONDS)).as("任务应已被提交执行").isTrue();
        assertThat(interruptedLatch.await(2, TimeUnit.SECONDS))
                .as("超时后剩余任务必须被取消，否则会在虚拟线程里空转到自己结束")
                .isTrue();
    }

    @Test
    @DisplayName("serial 超时后能中断正在跑的那一段")
    void serialTimesOutAndInterruptsTheRunningStage() throws InterruptedException {
        CountDownLatch interruptedLatch = new CountDownLatch(1);

        assertThatThrownBy(() -> orchestrator.serial(
                () -> sleepUntilInterrupted(interruptedLatch, "第一阶段"),
                value -> "不会走到这里",
                Duration.ofMillis(80)))
                .isInstanceOf(AsyncTimeoutException.class)
                .hasMessageContaining("serial");

        assertThat(interruptedLatch.await(2, TimeUnit.SECONDS))
                .as("第一段超时也必须被中断，而不是继续在后台跑")
                .isTrue();
    }

    @Test
    @DisplayName("serial 的第二段使用剩余预算，不会把总超时翻倍")
    void serialSharesTheTimeoutBudgetAcrossStages() {
        long start = System.nanoTime();

        assertThatThrownBy(() -> orchestrator.serial(
                () -> { sleep(150); return "第一段"; },
                value -> { sleep(5_000); return "第二段"; },
                Duration.ofMillis(400)))
                .isInstanceOf(AsyncTimeoutException.class)
                // 只断"总耗时 < 1500ms"是不够的：deadline 里的 `System.nanoTime() + timeout`
                // 被改成减法后，剩余预算算成负数、被 Math.max(1L, …) 夹到 1ns，第二段立刻超时，
                // 总耗时反而更短，上界断言照样绿（CI 上 run 51748005511 就是这么漏的，
                // asura-completablefuture 98.5% < 基线 100.0%）。
                // 真正的判据是"第二段拿到的预算是上一次剩下的那截"，它原样写在超时消息里：
                // 第一段睡 150ms，剩余应在 250ms 上下；变异后这里会是 PT0.000000001S。
                .satisfies(e -> {
                    String prefix = "serial 超时：";
                    assertThat(e.getMessage()).startsWith(prefix);
                    Duration remaining = Duration.parse(e.getMessage().substring(prefix.length()));
                    assertThat(remaining)
                            .as("第二段应拿到约 250ms 的剩余预算，实际 %s", remaining)
                            .isGreaterThanOrEqualTo(Duration.ofMillis(100))
                            .isLessThan(Duration.ofMillis(400));
                });

        long costMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        assertThat(costMillis).as("总耗时不该超过预算太多（各段各算一份就会出现 ~5s）").isLessThan(1_500L);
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
        CountDownLatch taskInterrupted = new CountDownLatch(1);
        Thread worker = new Thread(() -> {
            try {
                orchestrator.parallel(List.of(() -> sleepUntilInterrupted(taskInterrupted, "a")),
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
        assertThat(worker.isInterrupted())
                .as("中断标记必须回填给调用线程，否则上层再也看不出「是有人要我停」")
                .isTrue();
        assertThat(taskInterrupted.await(2, TimeUnit.SECONDS))
                .as("调用方被中断时，正在跑的任务也要被取消，否则它会继续占着虚拟线程")
                .isTrue();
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
        assertThat(worker.isInterrupted())
                .as("中断标记必须回填给调用线程")
                .isTrue();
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

    /** 睡到被中断为止，并记录：超时/取消必须真的打到线程上，而不是只把 future 标记成取消。 */
    private static String sleepUntilInterrupted(CountDownLatch interruptedLatch, String label) {
        try {
            Thread.sleep(5_000);
        } catch (InterruptedException e) {
            interruptedLatch.countDown();
            Thread.currentThread().interrupt();
            throw new IllegalStateException(label + " 被中断", e);
        }
        return label;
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
