package org.asura.async.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 异步相关配置。线程池参数与下游模拟延迟都从这里来，不再用 {@code @Value} 散落注入。
 * <p>
 * 旧实现里 {@code @ConfigurationProperties(prefix="async.task")} 只写在类上、字段却用
 * {@code @Value} 注入，等于一头用不上：改 {@code async.task.core-pool-size} 毫无效果。
 */
@ConfigurationProperties(prefix = "async")
public record AsyncProperties(Pool pool, Downstream downstream) {

    public AsyncProperties {
        if (pool == null) {
            pool = new Pool(4, 8, 100, "asura-async-", Duration.ofSeconds(60));
        }
        if (downstream == null) {
            downstream = new Downstream(
                    Duration.ofMillis(60), Duration.ofMillis(90), Duration.ofMillis(120),
                    Duration.ofSeconds(5), Duration.ofSeconds(8));
        }
    }

    /**
     * 线程池参数。队列必须有界，否则任务堆积到 OOM 才知道出问题。
     */
    public record Pool(int coreSize, int maxSize, int queueCapacity, String threadNamePrefix, Duration keepAlive) {
    }

    /**
     * 模拟下游延迟与超时。
     *
     * @param shippingTimeout 只管物流这一个降级项
     * @param overallTimeout  整个聚合的总闸。必须大于 {@code shippingTimeout}，否则物流降级永远走不到——
     *                        总闸会先把整个请求判死。要改其中一个，两个一起看。
     */
    public record Downstream(Duration customerDelay, Duration stockDelay, Duration shippingDelay,
                            Duration shippingTimeout, Duration overallTimeout) {
    }
}