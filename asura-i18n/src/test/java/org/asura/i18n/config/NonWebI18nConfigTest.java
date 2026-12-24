package org.asura.i18n.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * NonWebI18nConfig：定时任务与 @Async 线程的默认语言必须是 zh_CN。
 *
 * <p>原实现把 setLocale 写在 setThreadFactory 的 lambda 里，那是在"创建线程的那个线程"
 * 上执行的，新线程根本拿不到。这里的断言专门盯"任务真正执行的线程"。
 */
class NonWebI18nConfigTest {

    private final NonWebI18nConfig config = new NonWebI18nConfig();

    @AfterEach
    void tearDown() {
        LocaleContextHolder.resetLocaleContext();
    }

    @Test
    @DisplayName("非 Web 线程的默认语言固定为 zh_CN")
    void nonWebLocaleIsChinese() {
        assertThat(NonWebI18nConfig.NON_WEB_LOCALE).isEqualTo(Locale.of("zh", "CN"));
    }

    @Test
    @DisplayName("定时任务线程池跑任务时，线程里的 Locale 是 zh_CN，且不影响调用线程")
    void schedulerThreadGetsChineseLocale() throws InterruptedException {
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        ThreadPoolTaskScheduler scheduler = config.taskScheduler();
        scheduler.initialize();

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Locale> localeInTask = new AtomicReference<>();
        AtomicReference<String> threadName = new AtomicReference<>();
        try {
            scheduler.execute(() -> {
                localeInTask.set(LocaleContextHolder.getLocale());
                threadName.set(Thread.currentThread().getName());
                latch.countDown();
            });

            assertThat(latch.await(5, TimeUnit.SECONDS)).as("定时任务没有在 5 秒内执行").isTrue();
        } finally {
            scheduler.shutdown();
        }

        assertThat(localeInTask.get()).isEqualTo(NonWebI18nConfig.NON_WEB_LOCALE);
        assertThat(threadName.get()).isEqualTo("scheduled-i18n-task");
        assertThat(LocaleContextHolder.getLocale()).isEqualTo(Locale.ENGLISH);
    }

    @Test
    @DisplayName("async 线程池的线程同样拿到 zh_CN，而且是初始化过的")
    void asyncExecutorThreadGetsChineseLocale() throws InterruptedException {
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        ThreadPoolTaskExecutor executor = (ThreadPoolTaskExecutor) config.asyncConfigurer().getAsyncExecutor();

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Locale> localeInTask = new AtomicReference<>();
        AtomicReference<String> threadName = new AtomicReference<>();
        try {
            executor.execute(() -> {
                localeInTask.set(LocaleContextHolder.getLocale());
                threadName.set(Thread.currentThread().getName());
                latch.countDown();
            });

            assertThat(latch.await(5, TimeUnit.SECONDS)).as("异步任务没有在 5 秒内执行").isTrue();
        } finally {
            executor.shutdown();
        }

        assertThat(localeInTask.get()).isEqualTo(NonWebI18nConfig.NON_WEB_LOCALE);
        assertThat(threadName.get()).isEqualTo("async-i18n-task");
    }

    @Test
    @DisplayName("池参数要钉住：线程数、线程名前缀、关闭时等多久，改错了线上只会表现为「日志里线程名变了」")
    void poolTuningIsPinned() {
        ThreadPoolTaskScheduler scheduler = config.taskScheduler();
        try {
            assertThat(scheduler.getPoolSize()).isEqualTo(2);
            assertThat(scheduler.getThreadNamePrefix()).isEqualTo("scheduled-i18n-");
            // 这两个开关没有 getter，只能读字段：它们决定容器关闭时会不会把在跑的任务拦腰截断
            assertThat(ReflectionTestUtils.getField(scheduler, "waitForTasksToCompleteOnShutdown"))
                    .isEqualTo(Boolean.TRUE);
            assertThat(ReflectionTestUtils.getField(scheduler, "awaitTerminationMillis")).isEqualTo(30_000L);
        } finally {
            scheduler.shutdown();
        }

        ThreadPoolTaskExecutor executor = (ThreadPoolTaskExecutor) config.asyncConfigurer().getAsyncExecutor();
        try {
            assertThat(executor.getCorePoolSize()).isEqualTo(4);
            assertThat(executor.getMaxPoolSize()).isEqualTo(8);
            assertThat(executor.getThreadNamePrefix()).isEqualTo("async-i18n-");
            assertThat(ReflectionTestUtils.getField(executor, "waitForTasksToCompleteOnShutdown"))
                    .isEqualTo(Boolean.TRUE);
            assertThat(ReflectionTestUtils.getField(executor, "awaitTerminationMillis")).isEqualTo(30_000L);
        } finally {
            executor.shutdown();
        }
    }

    @Test
    @DisplayName("心跳任务只打日志，不抛异常")
    void heartbeatIsHarmless() {
        config.heartbeat();
    }

    @Test
    @DisplayName("AsyncConfigurer 每次都返回可用的 Executor")
    void asyncConfigurerReturnsExecutor() {
        Executor executor = config.asyncConfigurer().getAsyncExecutor();

        assertThat(executor).isInstanceOf(ThreadPoolTaskExecutor.class);
        ((ThreadPoolTaskExecutor) executor).shutdown();
    }

}