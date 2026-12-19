package org.asura.pulsar.config;

import java.util.concurrent.TimeUnit;
import org.apache.pulsar.client.api.DeadLetterPolicy;
import org.asura.pulsar.domain.OrderEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.pulsar.annotation.PulsarListenerConsumerBuilderCustomizer;

/**
 * 记账消费者的失败处理：负确认后延迟重投，重投次数用尽由 broker 转入死信 topic。
 *
 * <p>这里用 Pulsar 原生的 {@link DeadLetterPolicy}，而不是 Spring Pulsar 的
 * {@code DefaultPulsarConsumerErrorHandler}：</p>
 * <ul>
 *   <li>死信策略挂在订阅上，{@code pulsar-admin topics stats} 能直接看到
 *       {@code deadLetterPolicy}，运维不用翻代码就知道失败的消息去哪了；</li>
 *   <li>重投由 consumer 的负确认驱动，进程重启后策略仍然生效；</li>
 *   <li>Spring 的 recoverer 要在消费线程里再用 template 发一次，等于在消费者里做一次生产，
 *       多一条链路就多一种静默失败的方式。</li>
 * </ul>
 *
 * <p>负确认延迟必须显式配：默认 60 秒，一次瞬时故障要等一分钟才重试，实际等于没有重试。</p>
 */
@Configuration(proxyBeanMethods = false)
public class PulsarConsumerConfig {

    /** 负确认后的重投延迟。 */
    private static final long NACK_DELAY_MILLIS = 500L;

    /** 最多重投几次，用尽后消息转入死信。 */
    private static final int MAX_REDELIVER_COUNT = 2;

    @Bean
    PulsarListenerConsumerBuilderCustomizer<OrderEvent> billingConsumerCustomizer(PulsarTopics topics) {
        return builder -> builder
                .negativeAckRedeliveryDelay(NACK_DELAY_MILLIS, TimeUnit.MILLISECONDS)
                .deadLetterPolicy(DeadLetterPolicy.builder()
                        .maxRedeliverCount(MAX_REDELIVER_COUNT)
                        .deadLetterTopic(topics.deadLetterTopic())
                        .build());
    }
}