package org.asura.kafka.listener;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import org.asura.kafka.config.KafkaTopic;
import org.asura.kafka.domain.OrderEvent;
import org.asura.kafka.service.OrderEventPublisher;
import org.asura.kafka.service.EventTracker;
import org.asura.test.Wait;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.ContainerTestUtils;

/**
 * 端到端：真发、真收、真进死信。
 *
 * <p>用 spring-kafka-test 的嵌入式 broker（KRaft，进程内），不需要 Docker，
 * 也不需要本机装 Kafka——这是 Kafka 测试和 RabbitMQ/Redis 用 Testcontainers 不同的地方。</p>
 *
 * <p>topic 交给应用自己的 {@link org.asura.kafka.config.KafkaTopicConfig} 声明，
 * 这里不重复写 {@code topics}：两处都写容易出现"分区数不一致"，KafkaAdmin 建不出来就静默用错配置。</p>
 */
@SpringBootTest
@EmbeddedKafka(partitions = 3, bootstrapServersProperty = "spring.kafka.bootstrap-servers")
class OrderEventFlowIT {

    @Autowired
    private OrderEventPublisher publisher;

    @Autowired
    private EventTracker tracker;

    @Autowired
    private KafkaListenerEndpointRegistry registry;

    @BeforeEach
    void waitUntilListenersAssigned() {
        // 容器是在上下文刷新后才开始消费的。不等分配完就发消息，消息会在分区分配前的空窗里"看着像丢了"：
        // 用例超时，但消息其实还躺在 topic 里，于是表现为偶发失败（整类跑挂、单跑通过）。
        ContainerTestUtils.waitForAssignment(registry.getListenerContainer("orderEventsListener"), 3);
        ContainerTestUtils.waitForAssignment(registry.getListenerContainer("deadLetterListener"), 1);
        tracker.clear();
    }

    @Test
    @DisplayName("正常订单事件被消费")
    void shouldConsumeOrderEvent() {
        publisher.publish(new OrderEvent("order-ok", "机械键盘", 2, new BigDecimal("599.00")));

        Wait.until(() -> tracker.processed().stream().anyMatch(event -> "order-ok".equals(event.orderId())),
                Duration.ofSeconds(30), "订单事件没有被消费");

        OrderEvent processed = tracker.processed().stream()
                .filter(event -> "order-ok".equals(event.orderId()))
                .findFirst()
                .orElseThrow();
        assertThat(processed.quantity()).isEqualTo(2);
        assertThat(tracker.deadLetters()).isEmpty();
    }

    @Test
    @DisplayName("非法订单事件重试后进死信，且不被算作处理成功")
    void shouldDeadLetterInvalidEvent() {
        publisher.publish(new OrderEvent("order-bad", "机械键盘", 0, new BigDecimal("599.00")));

        Wait.until(() -> tracker.deadLetters().stream()
                        .anyMatch(dead -> "order-bad".equals(dead.event().orderId())),
                Duration.ofSeconds(30), "非法事件没有进入死信 topic");

        EventTracker.DeadLetter dead = tracker.deadLetters().stream()
                .filter(item -> "order-bad".equals(item.event().orderId()))
                .findFirst()
                .orElseThrow();
        // 失败原因来自被抛出的业务异常，说明是"消费失败后转投"，不是普通消息
        assertThat(dead.reason()).contains("订单数量非法");
        assertThat(tracker.processed()).noneMatch(event -> "order-bad".equals(event.orderId()));
    }
}