package org.asura.async.config;

import org.asura.async.service.AsyncFailureRecorder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * {@code AsyncConfigurer} 的两个返回值。
 *
 * <p>Spring Framework 7 不再从容器里自动发现 {@code AsyncUncaughtExceptionHandler} bean，
 * 只认 {@code getAsyncUncaughtExceptionHandler()} 的返回值——这条一旦被删掉，
 * {@code @Async void} 的异常就又回到"只打日志、没人知道"。
 */
class AsyncConfigurerConfigTest {

    @Test
    @DisplayName("异步执行器原样返回注入的那个，而不是让 Spring 自己去找")
    void returnsInjectedExecutor() {
        Executor executor = mock(Executor.class);
        AsyncConfigurerConfig config = new AsyncConfigurerConfig(new AsyncFailureRecorder(), executor);

        assertThat(config.getAsyncExecutor()).isSameAs(executor);
    }

    @Test
    @DisplayName("未捕获异常会被交到 recorder，而不是沉在日志里")
    void uncaughtExceptionReachesRecorder() throws Exception {
        AsyncFailureRecorder recorder = new AsyncFailureRecorder();
        AsyncConfigurerConfig config = new AsyncConfigurerConfig(recorder, mock(Executor.class));
        Method method = String.class.getMethod("length");

        config.getAsyncUncaughtExceptionHandler()
                .handleUncaughtException(new IllegalStateException("落库失败"), method);

        assertThat(recorder.snapshot()).hasSize(1);
        assertThat(recorder.snapshot().get(0)).contains("length").contains("IllegalStateException").contains("落库失败");
    }
}
