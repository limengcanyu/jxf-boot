package org.asura.disruptor.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Disruptor 的可调项。
 *
 * <p>不标 {@code @Component}：由 {@link DisruptorConfig} 上的 {@code @EnableConfigurationProperties}
 * 显式引入。用 {@code @Component} + 组件扫描时，"它是不是 bean"取决于包扫描路径，
 * 换个启动类或加了扫描限制就悄悄失效。
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "asura.disruptor")
public class DisruptorProperties {

    /** 环大小，必须是 2 的幂，默认 1024 */
    private int bufferSize = 1024;

    /** 等待策略：BLOCKING / SLEEPING / YIELDING */
    private WaitStrategyType waitStrategy = WaitStrategyType.SLEEPING;

    public enum WaitStrategyType {
        /** 阻塞等待，CPU 占用最低，延迟最高，适合吞吐优先 */
        BLOCKING,
        /** 先自旋再 sleep，延迟与 CPU 的折中，默认 */
        SLEEPING,
        /** 纯自旋，延迟最低，CPU 占用高，适合低延迟场景 */
        YIELDING
    }
}