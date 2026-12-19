package org.asura.async.config;

import org.asura.async.service.AsyncFailureRecorder;
import org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.AsyncConfigurer;

import java.util.concurrent.Executor;

/**
 * 异步的全局约定：用哪个线程池、{@code void} 异步方法的异常交给谁。
 * <p>
 * 必须实现 {@link AsyncConfigurer}：Spring Framework 7 不再从容器里自动发现
 * {@code AsyncUncaughtExceptionHandler} 类型的 bean，只认这里返回的实例。
 * 只声明一个 handler bean 而不实现本接口，异常会静默进日志（旧实现就是这样丢的）。
 */
@Configuration
public class AsyncConfigurerConfig implements AsyncConfigurer {

    private final AsyncFailureRecorder recorder;
    private final Executor asyncExecutor;

    public AsyncConfigurerConfig(AsyncFailureRecorder recorder,
                                 @Qualifier(AsyncExecutorConfig.EXECUTOR_BEAN) Executor asyncExecutor) {
        this.recorder = recorder;
        this.asyncExecutor = asyncExecutor;
    }

    @Override
    public Executor getAsyncExecutor() {
        return asyncExecutor;
    }

    @Override
    public AsyncUncaughtExceptionHandler getAsyncUncaughtExceptionHandler() {
        return recorder::record;
    }
}