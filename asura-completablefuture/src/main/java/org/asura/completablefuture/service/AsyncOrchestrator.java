package org.asura.completablefuture.service;

import lombok.extern.slf4j.Slf4j;
import org.asura.completablefuture.common.exception.AsyncTaskException;
import org.asura.completablefuture.common.exception.AsyncTimeoutException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * CompletableFuture 编排：把超时、异常、取消统一收口。
 *
 * 约定的三条：
 * 1. 每个任务都跑在虚拟线程上，不占平台线程；
 * 2. 所有等待都有超时，超时立即 cancel，不让任务在后台空转；
 * 3. 失败抛 AsyncTaskException 并保留 cause，绝不返回 null 让调用方猜。
 */
@Slf4j
@Service
public class AsyncOrchestrator {

    private final ExecutorService executor;

    public AsyncOrchestrator(@Qualifier("virtualThreadExecutor") ExecutorService executor) {
        this.executor = executor;
    }

    /**
     * 提交任务，不阻塞。
     *
     * 不用 CompletableFuture.supplyAsync 直接提交：对它调 cancel(true) 只会把结果标记成取消，
     * 不会中断正在跑的线程，阻塞中的任务会继续占着虚拟线程直到自己结束。
     * 这里自己持有执行线程引用，cancel 时补一次 interrupt。
     */
    public <T> CompletableFuture<T> supply(Supplier<T> task) {
        CompletableFuture<T> future = new CompletableFuture<>();
        AtomicReference<Thread> runner = new AtomicReference<>();

        future.whenComplete((value, error) -> {
            if (future.isCancelled()) {
                Thread thread = runner.get();
                if (thread != null) {
                    thread.interrupt();
                }
            }
        });

        executor.execute(() -> {
            if (future.isCancelled()) {
                return;
            }
            runner.set(Thread.currentThread());
            try {
                future.complete(task.get());
            } catch (Throwable error) {
                future.completeExceptionally(error);
            }
        });
        return future;
    }

    /** 单个任务，同步等结果 */
    public <T> T call(Supplier<T> task, Duration timeout) {
        return await(supply(task), timeout, "call");
    }

    /**
     * 并行执行，全部成功后按提交顺序返回结果。
     * 任一任务失败或整体超时：取消其余任务并抛异常。
     */
    public <T> List<T> parallel(List<Supplier<T>> tasks, Duration timeout) {
        List<CompletableFuture<T>> futures = new ArrayList<>(tasks.size());
        for (Supplier<T> task : tasks) {
            futures.add(supply(task));
        }

        try {
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                    .get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            cancelAll(futures);
            throw new AsyncTimeoutException("并行任务超时：" + timeout, e);
        } catch (ExecutionException e) {
            cancelAll(futures);
            throw new AsyncTaskException("并行任务失败：" + e.getCause().getMessage(), e.getCause());
        } catch (InterruptedException e) {
            cancelAll(futures);
            Thread.currentThread().interrupt();
            throw new AsyncTaskException("并行任务被中断", e);
        }

        // 此时所有 future 已完成，join 不会阻塞
        return futures.stream().map(CompletableFuture::join).toList();
    }

    /**
     * 取最快成功的那个，其余任务立即取消。
     * 注意不是 CompletableFuture.anyOf：anyOf 会把"第一个失败"也当成结果返回。
     */
    public <T> T anyOf(List<Supplier<T>> tasks, Duration timeout) {
        if (tasks.isEmpty()) {
            throw new IllegalArgumentException("任务列表不能为空");
        }

        List<CompletableFuture<T>> futures = new ArrayList<>(tasks.size());
        for (Supplier<T> task : tasks) {
            futures.add(supply(task));
        }

        CompletableFuture<T> winner = new CompletableFuture<>();
        AtomicInteger remaining = new AtomicInteger(futures.size());
        for (CompletableFuture<T> future : futures) {
            future.whenComplete((value, error) -> {
                if (error == null) {
                    if (winner.complete(value)) {
                        cancelOthers(futures, future);
                    }
                } else if (remaining.decrementAndGet() == 0) {
                    winner.completeExceptionally(new AsyncTaskException("所有任务均失败", error));
                }
            });
        }

        return await(winner, timeout, "anyOf");
    }

    /** 串行：后一个任务依赖前一个的结果 */
    public <A, B> B serial(Supplier<A> first, Function<A, B> second, Duration timeout) {
        CompletableFuture<B> future = supply(first).thenCompose(a -> supply(() -> second.apply(a)));
        return await(future, timeout, "serial");
    }

    private <T> T await(CompletableFuture<T> future, Duration timeout, String scene) {
        try {
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new AsyncTimeoutException(scene + " 超时：" + timeout, e);
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new AsyncTaskException(scene + " 被中断", e);
        } catch (ExecutionException e) {
            throw new AsyncTaskException(scene + " 失败：" + e.getCause().getMessage(), e.getCause());
        }
    }

    private void cancelAll(List<? extends CompletableFuture<?>> futures) {
        futures.forEach(future -> future.cancel(true));
    }

    private void cancelOthers(List<? extends CompletableFuture<?>> futures, CompletableFuture<?> winner) {
        for (CompletableFuture<?> future : futures) {
            if (future != winner) {
                future.cancel(true);
            }
        }
    }
}
