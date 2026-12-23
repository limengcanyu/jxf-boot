package org.asura.configuration.processor.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 线程池属性，前缀 {@code async.task}。
 *
 * <p>这里<b>只</b>用 {@code @ConfigurationProperties}，不再给字段加 {@code @Value}。
 * 两者同时存在时，{@code @Value} 先注入（键是顶层的 {@code corePoolSize}，根本没有前缀），
 * 随后 {@code @ConfigurationProperties} 绑定再把它覆盖掉——结果是"看起来能跑"，
 * 实际靠的是两个 BeanPostProcessor 的固定执行顺序。少配一个键也不会报错，
 * 只会安静地用 {@code @Value} 的默认值，把配置漏写掩盖过去。</p>
 *
 * <p>四个参数在构造器里校验，而不是留给 {@code ThreadPoolExecutor} 的构造函数。后者抛的是
 * {@code maximumPoolSize must be positive} 这种英文，既不说哪个键错了也不带实际值；
 * 而 {@code queue-capacity} 为负数时它<b>不报错</b>，静默按 0 处理（队列变成 {@code SynchronousQueue}），
 * 队列就此消失，配置写错了毫无提示。</p>
 *
 * @param corePoolSize     核心线程数，默认 10
 * @param maxPoolSize      最大线程数，默认 200
 * @param queueCapacity    队列容量，默认 10；0 表示不排队、满了直接扩到 maxPoolSize
 * @param threadNamePrefix 线程名前缀，默认 asura-
 */
@ConfigurationProperties("async.task")
public record AsyncTaskProperties(
        @DefaultValue("10") int corePoolSize,
        @DefaultValue("200") int maxPoolSize,
        @DefaultValue("10") int queueCapacity,
        @DefaultValue("asura-") String threadNamePrefix) {

    private static final String KEY = "async.task.";

    public AsyncTaskProperties {
        if (corePoolSize < 0) {
            throw new IllegalArgumentException(KEY + "core-pool-size 不能为负，实际为：" + corePoolSize);
        }
        if (maxPoolSize <= 0) {
            throw new IllegalArgumentException(KEY + "max-pool-size 必须大于 0，实际为：" + maxPoolSize);
        }
        if (maxPoolSize < corePoolSize) {
            throw new IllegalArgumentException(KEY + "max-pool-size（" + maxPoolSize + "）不能小于 "
                    + KEY + "core-pool-size（" + corePoolSize + "）");
        }
        if (queueCapacity < 0) {
            throw new IllegalArgumentException(KEY + "queue-capacity 不能为负"
                    + "（0 表示不排队、直接扩到 max-pool-size），实际为：" + queueCapacity);
        }
        if (threadNamePrefix == null || threadNamePrefix.isBlank()) {
            throw new IllegalArgumentException(KEY + "thread-name-prefix 不能为空");
        }
    }

}