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
 * @param corePoolSize     核心线程数，默认 10
 * @param maxPoolSize      最大线程数，默认 200
 * @param queueCapacity    队列容量，默认 10
 * @param threadNamePrefix 线程名前缀，默认 asura-
 */
@ConfigurationProperties("async.task")
public record AsyncTaskProperties(
        @DefaultValue("10") int corePoolSize,
        @DefaultValue("200") int maxPoolSize,
        @DefaultValue("10") int queueCapacity,
        @DefaultValue("asura-") String threadNamePrefix) {
}