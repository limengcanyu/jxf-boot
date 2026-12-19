package org.asura.redisson.executor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.api.RExecutorFuture;
import org.redisson.api.RScheduledExecutorService;
import org.redisson.api.RedissonClient;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 分布式任务提交与等待结果。
 *
 * <p>重点是"等待必须有上限"：超时、中断、远端抛异常三种情况都要变成带 error 的结果对象，
 * 不能把异常抛到 Web 层——那样一个慢任务就能把 Tomcat 线程占死。
 */
class DistributedTaskServiceTest {

    private final RedissonClient redissonClient = mock(RedissonClient.class);
    private final DistributedTaskService service = new DistributedTaskService(redissonClient);

    private RExecutorFuture<Long> stubFuture() {
        @SuppressWarnings("unchecked")
        RExecutorFuture<Long> future = mock(RExecutorFuture.class);
        RScheduledExecutorService executor = mock(RScheduledExecutorService.class);
        when(redissonClient.getExecutorService(TaskWorkerRegistrar.EXECUTOR_NAME)).thenReturn(executor);
        when(executor.submit(any(SumTask.class))).thenReturn(future);
        when(future.getTaskId()).thenReturn("task-1");
        return future;
    }

    @Test
    @DisplayName("成功：返回 done=true 与结果")
    void success() throws Exception {
        RExecutorFuture<Long> future = stubFuture();
        when(future.get(10_000L, TimeUnit.MILLISECONDS)).thenReturn(500500L);

        DistributedTaskService.TaskResult result = service.submitSum(1, 1000, Duration.ofSeconds(10));

        assertThat(result.done()).isTrue();
        assertThat(result.result()).isEqualTo(500500L);
        assertThat(result.error()).isNull();
        assertThat(result.taskId()).isEqualTo("task-1");
    }

    @Test
    @DisplayName("超时：done=false，error 是“等待任务结果超时”，不抛异常")
    void timeout() throws Exception {
        RExecutorFuture<Long> future = stubFuture();
        when(future.get(100L, TimeUnit.MILLISECONDS)).thenThrow(new TimeoutException());

        DistributedTaskService.TaskResult result = service.submitSum(1, 10, Duration.ofMillis(100));

        assertThat(result.done()).isFalse();
        assertThat(result.error()).contains("超时");
        assertThat(result.taskId()).isEqualTo("task-1");
    }

    @Test
    @DisplayName("中断：恢复中断标记并返回失败结果")
    void interrupted() throws Exception {
        RExecutorFuture<Long> future = stubFuture();
        when(future.get(anyLong(), eq(TimeUnit.MILLISECONDS))).thenThrow(new InterruptedException());
        Thread.interrupted();

        DistributedTaskService.TaskResult result = service.submitSum(1, 10, Duration.ofSeconds(1));

        assertThat(result.done()).isFalse();
        assertThat(result.error()).contains("中断");
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        Thread.interrupted();
    }

    @Test
    @DisplayName("远端抛异常：把 cause 的 message 带出来")
    void executionFailure() throws Exception {
        RExecutorFuture<Long> future = stubFuture();
        when(future.get(anyLong(), eq(TimeUnit.MILLISECONDS)))
                .thenThrow(new ExecutionException(new IllegalStateException("worker 挂了")));

        DistributedTaskService.TaskResult result = service.submitSum(1, 10, Duration.ofSeconds(1));

        assertThat(result.done()).isFalse();
        assertThat(result.error()).isEqualTo("worker 挂了");
    }

    @Test
    @DisplayName("ExecutionException 没有 cause 时不能 NPE")
    void executionFailureWithoutCause() throws Exception {
        RExecutorFuture<Long> future = stubFuture();
        when(future.get(anyLong(), eq(TimeUnit.MILLISECONDS)))
                .thenThrow(new ExecutionException("raw", null));

        DistributedTaskService.TaskResult result = service.submitSum(1, 10, Duration.ofSeconds(1));

        assertThat(result.done()).isFalse();
        assertThat(result.error()).contains("raw");
    }

    @Test
    @DisplayName("没有 message 的远端异常要兜底成异常类名，不能返回 error=null")
    void executionFailureWithoutMessage() throws Exception {
        RExecutorFuture<Long> future = stubFuture();
        when(future.get(anyLong(), eq(TimeUnit.MILLISECONDS)))
                .thenThrow(new ExecutionException(new NullPointerException()));

        DistributedTaskService.TaskResult result = service.submitSum(1, 10, Duration.ofSeconds(1));

        assertThat(result.done()).isFalse();
        assertThat(result.error()).isEqualTo("NullPointerException");
    }

    @Test
    @DisplayName("空串 message 同样兜底成异常类名")
    void executionFailureWithBlankMessage() throws Exception {
        RExecutorFuture<Long> future = stubFuture();
        when(future.get(anyLong(), eq(TimeUnit.MILLISECONDS)))
                .thenThrow(new ExecutionException(new IllegalStateException("   ")));

        DistributedTaskService.TaskResult result = service.submitSum(1, 10, Duration.ofSeconds(1));

        assertThat(result.error()).isEqualTo("IllegalStateException");
    }

    @Test
    @DisplayName("超时时间缺失、0 或负数在提交前就拒，避免无限等待")
    void rejectsInvalidTimeout() {
        assertThatThrownBy(() -> service.submitSum(1, 10, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("timeout");
        assertThatThrownBy(() -> service.submitSum(1, 10, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.submitSum(1, 10, Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("任务提交到固定名字的 executor，参数随任务带过去")
    void submitsToNamedExecutor() {
        RExecutorFuture<Long> future = stubFuture();
        try {
            when(future.get(anyLong(), eq(TimeUnit.MILLISECONDS))).thenReturn(1L);
        } catch (Exception ignored) {
        }

        service.submitSum(2, 3, Duration.ofSeconds(1));

        verify(redissonClient).getExecutorService("asura:executor");
    }
}