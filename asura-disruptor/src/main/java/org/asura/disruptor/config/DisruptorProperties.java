package org.asura.disruptor.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Getter
@Setter
@Component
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
