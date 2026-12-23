package org.asura.kafka.listener;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.asura.kafka.config.KafkaTopic;
import org.asura.kafka.domain.OrderEvent;
import org.asura.kafka.service.OrderEventPublisher;
import org.asura.kafka.service.EventTracker;
import org.asura.test.Wait;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.kafka.test.utils.KafkaTestUtils;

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

    @Autowired
    private EmbeddedKafkaBroker embeddedKafka;

    @Autowired
    private KafkaProperties kafkaProperties;


    /**
     * 绕过应用的 {@code JsonSerializer} 直接发原始字节。
     *
     * <p>用 {@code kafkaTemplate.send(topic, key, "字符串")} 发"坏 JSON"其实是错的：JsonSerializer
     * 会把这串字符再包一层引号，落到 topic 上是一段合法的 JSON 字符串，测到的坏报文并不是想测的那个。</p>
     */
    private void sendRawBytes(String key, String payload) {
        Map<String, Object> props = KafkaTestUtils.producerProps(embeddedKafka);
        try (KafkaProducer<String, byte[]> producer = new KafkaProducer<>(
                props, new StringSerializer(), new ByteArraySerializer())) {
            producer.send(new ProducerRecord<>(KafkaTopic.ORDER_EVENTS, key,
                    payload.getBytes(StandardCharsets.UTF_8))).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException("发送原始报文失败", e);
        }
    }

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
                        .anyMatch(dead -> "order-bad".equals(dead.orderId())),
                Duration.ofSeconds(30), "非法事件没有进入死信 topic");

        EventTracker.DeadLetter dead = tracker.deadLetters().stream()
                .filter(item -> "order-bad".equals(item.orderId()))
                .findFirst()
                .orElseThrow();
        // 失败原因来自被抛出的业务异常，说明是"消费失败后转投"，不是普通消息
        assertThat(dead.reason()).contains("订单数量非法");
        assertThat(tracker.processed()).noneMatch(event -> "order-bad".equals(event.orderId()));
    }

    @Test
    @DisplayName("Kafka 这条链路跑在 Jackson 3 上，不是 Jackson 2")
    void kafkaJsonStackIsJackson3() {
        // 这个只能用"断言跑的是哪个实现"来验：换回 Jackson 2 的 JsonSerializer/JsonDeserializer，
        // 所有功能用例照样全绿（报文形状一样、Offset 一样），但进程里就又有了两套 JSON 默认值。
        assertThat(kafkaProperties.getProducer().getValueSerializer()).isEqualTo(JacksonJsonSerializer.class);
        assertThat(kafkaProperties.getConsumer().getProperties())
                .containsEntry("spring.deserializer.value.delegate.class",
                        "org.springframework.kafka.support.serializer.JacksonJsonDeserializer");

        // 消费端同理：外层是兜异常的 ErrorHandlingDeserializer，真正干活的 delegate 必须是 Jackson 3 的那支
        assertThat(kafkaProperties.getConsumer().getValueDeserializer())
                .isEqualTo(ErrorHandlingDeserializer.class);
        assertThat(kafkaProperties.getConsumer().getProperties())
                .containsEntry("spring.deserializer.value.delegate.class",
                        "org.springframework.kafka.support.serializer.JacksonJsonDeserializer");
    }

    @Test
    @DisplayName("反序列化不了的报文也要落进死信记录，不能静默消失")
    void undeserializablePayloadIsTrackedInDeadLetters() {
        // 不是 OrderEvent 的 JSON：走的是"反序列化就失败"，和上面那条"业务校验抛异常"是两条完全不同的路径。
        // 这条路径最容易出事——recoverer 把原始 payload 投进 DLT，而 DLT 消费者照样按 OrderEvent 反序列化。
        sendRawBytes("order-broken", "{\"orderId\":");

        Wait.until(() -> tracker.deadLetters().stream()
                        .anyMatch(dead -> "order-broken".equals(dead.key())),
                Duration.ofSeconds(20),
                "坏报文应当出现在死信记录里（order-broken）");

        EventTracker.DeadLetter dead = tracker.deadLetters().stream()
                .filter(item -> "order-broken".equals(item.key()))
                .findFirst()
                .orElseThrow();
        // 原始报文体被原样保留，且原因里能看出是反序列化失败——不是业务异常
        assertThat(dead.reason()).contains("failed to deserialize");
        // 关键：payload 必须是原文。走 JsonSerializer 时 byte[] 会被编成 base64
        // （"{\"orderId\":" -> "IntcIm9yZGVySWRcIjoi"），死信里只剩一串看不懂的字符，
        // 而"能看到原始报文"恰恰是死信存在的理由
        assertThat(dead.payload()).isEqualTo("{\"orderId\":");
    }

    @Test
    @DisplayName("坏报文之后，同一分区的好消息仍然能消费：分区不能被一条坏消息卡死")
    void partitionIsNotStuckAfterBadPayload() {
        // 这条是回归测试的核心：JsonDeserializer 直接在 poll() 阶段抛异常时，容器会 seek 回原 offset，
        // 同一条坏消息无限重试，后面的消息永远轮不到。换成 ErrorHandlingDeserializer 后才解耦。
        sendRawBytes("order-poison", "{\"orderId\":");
        // 好消息走正常发布链路（OrderEvent -> JSON），确保"能不能继续消费"测的是业务消息而不是我又编错的一段 JSON
        publisher.publish(new OrderEvent("order-after-poison", "显示器", 2, new BigDecimal("1299.00")));

        Wait.until(() -> tracker.processed().stream()
                        .anyMatch(event -> "order-after-poison".equals(event.orderId())),
                Duration.ofSeconds(20),
                "坏报文之后的好消息应当被消费（分区没被卡住）");
    }
}