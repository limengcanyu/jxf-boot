package org.asura.i18n.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.scheduling.annotation.AsyncConfigurer;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.util.Locale;
import java.util.concurrent.Executor;

/**
 * 非 Web 线程（定时任务、{@code @Async}）的默认语言。
 *
 * <p>这些线程不在请求链路里，没有 {@code Accept-Language}，{@code LocaleContextHolder}
 * 拿到的就是 JVM 默认语言——通常是系统语言，跟业务想要的语言不是一回事。
 *
 * <p>关键在于设置时机。原来写的是：
 * <pre>
 * scheduler.setThreadFactory(runnable -&gt; {
 *     Thread thread = new Thread(runnable);
 *     LocaleContextHolder.setLocale(Locale.of("zh", "CN"));   // 错
 *     return thread;
 * });
 * </pre>
 * {@code setThreadFactory} 的 lambda 在<b>创建线程的那个线程</b>上执行（也就是启动线程池的线程），
 * 它设的是那个线程的 {@code ThreadLocal}，跟新线程没有关系。必须把设置挪到 {@code run()} 里面，
 * 也就是新线程真正开始干活的第一行。
 */
@Configuration
@EnableScheduling
@EnableAsync
public class NonWebI18nConfig {

    private static final Logger log = LoggerFactory.getLogger(NonWebI18nConfig.class);

    /** 非 Web 线程的默认语言。要改就改这里，别在别处再设一遍。 */
    public static final Locale NON_WEB_LOCALE = Locale.of("zh", "CN");

    /**
     * 包一层：新线程一开始就先设好 Locale，再去执行任务本体。
     */
    private static Thread wrap(Runnable runnable, String name) {
        return new Thread(() -> {
            LocaleContextHolder.setLocale(NON_WEB_LOCALE);
            runnable.run();
        }, name);
    }

    /**
     * 定时任务线程池。
     *
     * <p>必须是 {@code TaskScheduler} 类型的 bean，{@code ScheduledAnnotationBeanPostProcessor}
     * 才会拿它来跑 {@code @Scheduled}。不提供的话 Spring 自己造一个单线程的
     * {@code scheduling-1}，那时候这个类里配的 threadFactory 完全没参与——
     * 实测补上之前日志里打出来的就是 {@code scheduling-1} 加 JVM 默认的 {@code zh_CN_#Hans}。
     *
     * <p>这里是 {@code @Bean}，容器会负责调 {@code afterPropertiesSet()}，不要再手动
     * {@code initialize()}。
     */
    @Bean
    public ThreadPoolTaskScheduler taskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(2);
        scheduler.setThreadNamePrefix("scheduled-i18n-");
        scheduler.setWaitForTasksToCompleteOnShutdown(true);
        scheduler.setAwaitTerminationSeconds(30);
        scheduler.setThreadFactory(runnable -> wrap(runnable, "scheduled-i18n-task"));
        return scheduler;
    }

    @Bean
    public AsyncConfigurer asyncConfigurer() {
        return new AsyncConfigurer() {
            @Override
            public Executor getAsyncExecutor() {
                ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
                executor.setCorePoolSize(4);
                executor.setMaxPoolSize(8);
                executor.setThreadNamePrefix("async-i18n-");
                executor.setWaitForTasksToCompleteOnShutdown(true);
                executor.setAwaitTerminationSeconds(30);
                executor.setThreadFactory(runnable -> wrap(runnable, "async-i18n-task"));
                // 这个 executor 不是 Spring bean（它只是 AsyncConfigurer 内部返回的对象），
                // 容器不会替它调 afterPropertiesSet()，必须自己初始化。
                // 漏了这行的话，第一次调用 @Async 就报 "ThreadPoolTaskExecutor not initialized"，
                // 而堆栈里只能看到一个业务侧的空指针样子的错误。
                executor.initialize();
                return executor;
            }
        };
    }

    /**
     * 一个真实的定时消费者。原来 {@code @EnableScheduling} / {@code @EnableAsync} 都开了，
     * 但整个模块里没有一个 {@code @Scheduled} 或 {@code @Async} 方法——也就是说
     * "非 Web 环境国际化"这个卖点没有任何地方在用，改对了也没人看得见。
     *
     * <p>默认每分钟打一行 debug，用来在本地确认定时线程确实拿到了中文；
     * 想快点看到就设 {@code asura.i18n.heartbeat-ms=5000}。
     */
    @Scheduled(fixedDelayString = "${asura.i18n.heartbeat-ms:60000}")
    public void heartbeat() {
        log.debug("定时任务线程的 Locale：{}（线程 {}）", LocaleContextHolder.getLocale(),
                Thread.currentThread().getName());
    }

}