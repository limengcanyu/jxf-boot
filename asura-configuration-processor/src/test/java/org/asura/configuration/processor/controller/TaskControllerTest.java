package org.asura.configuration.processor.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.asura.configuration.processor.config.AsyncTaskProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * 任务接口的边界：参数校验、成功路径，以及三种"任务没跑成"的收尾。
 *
 * <p>这里用 mock 的 executor 而不是真线程池：三条失败路径（中断、执行异常、超时）
 * 用真池几乎造不出来——尤其超时，要么真等 5 秒。让 {@code Future.get} 直接抛，
 * 才能稳定覆盖 return 之前的收尾逻辑。
 */
class TaskControllerTest {

    private final ThreadPoolTaskExecutor executor = mock(ThreadPoolTaskExecutor.class);

    private final AsyncTaskProperties properties = new AsyncTaskProperties(50, 60, 200, "samuro-");

    private TaskController controller() {
        return new TaskController(executor, properties);
    }

    @SuppressWarnings("unchecked")
    private Future<String> futureReturning(String name) throws Exception {
        Future<String> future = mock(Future.class);
        when(future.get(anyLong(), any(TimeUnit.class))).thenReturn(name);
        return future;
    }

    @SuppressWarnings("unchecked")
    private Future<String> futureFailing(Exception failure) throws Exception {
        Future<String> future = mock(Future.class);
        when(future.get(anyLong(), any(TimeUnit.class))).thenThrow(failure);
        return future;
    }

    @AfterEach
    void clearInterruptFlag() {
        Thread.interrupted();
    }

    @Test
    @DisplayName("count 小于 1 直接 400，不往池子里提交任何任务")
    void rejectsCountBelowRange() {
        ResponseEntity<List<String>> response = controller().run(0);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).containsExactly("count 取值范围 1~20");
    }

    @Test
    @DisplayName("count 大于 20 也是 400")
    void rejectsCountAboveRange() {
        assertThat(controller().run(21).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("count=1 是合法下界：写成 <=1 就变成「一个任务也不许提交」")
    void acceptsLowerBoundary() throws Exception {
        // 先造好 future 再 stub：futureReturning 内部也有 when(...)，塞进 thenReturn 会 UnfinishedStubbing
        Future<String> only = futureReturning("samuro-1");
        when(executor.submit(any(Callable.class))).thenReturn(only);

        ResponseEntity<List<String>> response = controller().run(1);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsExactly("samuro-1");
    }

    @Test
    @DisplayName("count=20 是合法上界：写成 >20 之外的边界会把最大批量挡掉")
    @SuppressWarnings("unchecked")
    void acceptsUpperBoundary() throws Exception {
        Future<String>[] futures = new Future[20];
        for (int i = 0; i < 20; i++) {
            futures[i] = futureReturning("samuro-" + i);
        }
        when(executor.submit(any(Callable.class))).thenReturn(futures[0], java.util.Arrays.copyOfRange(futures, 1, 20));

        ResponseEntity<List<String>> response = controller().run(20);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).hasSize(20).startsWith("samuro-0").endsWith("samuro-19");
    }

    @Test
    @DisplayName("正常提交：返回每条任务实际所在线程，顺序与提交顺序一致")
    void returnsThreadNamesInOrder() throws Exception {
        // 先造好三条 future 再传：helper 内部自带 stubbing，塞进 thenReturn 会让前一个悬空
        Future<String> first = futureReturning("samuro-1");
        Future<String> second = futureReturning("samuro-2");
        Future<String> third = futureReturning("samuro-3");
        when(executor.submit(any(Callable.class))).thenReturn(first, second, third);

        ResponseEntity<List<String>> response = controller().run(3);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsExactly("samuro-1", "samuro-2", "samuro-3");
    }

    @Test
    @DisplayName("提交时被执行器拒绝（如池已关闭）直接向上抛，不伪装成 200")
    void submissionFailurePropagates() {
        when(executor.submit(any(Callable.class))).thenThrow(new IllegalStateException("pool closed"));

        assertThatThrownBy(() -> controller().run(1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("pool closed");
    }

    @Test
    @DisplayName("等待被中断：返回 500 并把中断标记还回去，不吞掉")
    void interruptedWhileWaiting() throws Exception {
        Future<String> interrupted = futureFailing(new InterruptedException("stop"));
        when(executor.submit(any(Callable.class))).thenReturn(interrupted);

        ResponseEntity<List<String>> response = controller().run(1);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody()).containsExactly("等待任务被中断");
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
    }

    @Test
    @DisplayName("任务抛异常：500 且把原因带出来")
    void executionFailureReported() throws Exception {
        Future<String> failed = futureFailing(new ExecutionException(new IllegalStateException("boom")));
        when(executor.submit(any(Callable.class))).thenReturn(failed);

        ResponseEntity<List<String>> response = controller().run(1);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody().get(0)).startsWith("任务执行失败：");
    }

    @Test
    @DisplayName("任务超时：同样 500，不是无限等")
    void timeoutReported() throws Exception {
        Future<String> timedOut = futureFailing(new TimeoutException("5s"));
        when(executor.submit(any(Callable.class))).thenReturn(timedOut);

        ResponseEntity<List<String>> response = controller().run(1);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody().get(0)).startsWith("任务执行失败：");
    }

    @Test
    @DisplayName("/task/pool 打出的参数来自绑定结果，不是写死的")
    void poolReflectsBoundProperties() {
        when(executor.getActiveCount()).thenReturn(7);

        ResponseEntity<String> response = controller().pool();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo("core=50 max=60 queue=200 prefix=samuro- active=7");
    }

    @Test
    @DisplayName("只允许带超时的 get：无参 get 会把请求线程挂死")
    void alwaysUsesTimedGet() throws Exception {
        Future<String> future = futureReturning("x");
        when(executor.submit(any(Callable.class))).thenReturn(future);

        controller().run(1);

        verify(future).get(5L, TimeUnit.SECONDS);
        verify(future, never()).get();
    }
}