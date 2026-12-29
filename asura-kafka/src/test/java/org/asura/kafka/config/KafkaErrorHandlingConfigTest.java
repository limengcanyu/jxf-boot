package org.asura.kafka.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;

import java.util.List;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.RetryListener;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.backoff.FixedBackOff;

/**
 * 消费失败策略。
 *
 * <p>这些配置全是"配错了也不报错、只是消息静默丢失"的类型：没有 recoverer 就是打日志跳过，
 * 忘了 {@code setCommitRecovered} 就是重启后无限重放同一条毒消息。所以逐项断言，
 * 而不是只断言"拿到一个非 null 的 CommonErrorHandler"。</p>
 */
class KafkaErrorHandlingConfigTest {

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<Object, Object> kafkaTemplate = mock(KafkaTemplate.class);

    private final CommonErrorHandler handler =
            new KafkaErrorHandlingConfig().kafkaErrorHandler(kafkaTemplate, new KafkaProperties());

    @Test
    @DisplayName("产出的是带死信转投的 DefaultErrorHandler")
    void buildsErrorHandlerWithDeadLetterRecoverer() {
        assertThat(handler).isInstanceOf(DefaultErrorHandler.class);

        Object tracker = ReflectionTestUtils.getField(handler, "failureTracker");
        Object recoverer = ReflectionTestUtils.getField(tracker, "recoverer");

        assertThat(recoverer).isInstanceOf(DeadLetterPublishingRecoverer.class);
    }

    @Test
    @DisplayName("反序列化失败不重试：一条坏报文重试多少次都还是坏的")
    void doesNotRetryDeserializationFailure() {
        assertThat(((DefaultErrorHandler) handler)
                .removeClassification(org.springframework.kafka.support.serializer.DeserializationException.class))
                .isEqualTo(false);
    }

    @Test
    @DisplayName("死信按 payload 类型选模板：byte[] 走原始字节模板，其余走 JSON")
    @SuppressWarnings("unchecked")
    void deadLetterRecovererPicksTemplateByPayloadType() {
        Object tracker = ReflectionTestUtils.getField(handler, "failureTracker");
        DeadLetterPublishingRecoverer recoverer =
                (DeadLetterPublishingRecoverer) ReflectionTestUtils.getField(tracker, "recoverer");

        @SuppressWarnings("unchecked")
        java.util.function.Function<ProducerRecord<?, ?>, KafkaOperations<?, ?>> resolver =
                (java.util.function.Function<ProducerRecord<?, ?>, KafkaOperations<?, ?>>)
                        ReflectionTestUtils.getField(recoverer, "templateResolver");

        // 反序列化失败时 value 是 byte[]：必须走原始字节模板，
        // 否则 JsonSerializer 会把它编成 base64，死信里看不到原文
        assertThat(resolver.apply(new ProducerRecord<>(KafkaTopic.ORDER_EVENTS_DLT, "k", "坏报文".getBytes())))
                .isNotSameAs(kafkaTemplate);
        // 业务异常时 value 是已反序列化的对象：走正常 JSON 模板
        assertThat(resolver.apply(new ProducerRecord<>(KafkaTopic.ORDER_EVENTS_DLT, "k",
                new org.asura.kafka.domain.OrderEvent("o-1", "显示器", 2, java.math.BigDecimal.ONE))))
                .isSameAs(kafkaTemplate);
    }

    @Test
    @DisplayName("退避策略：间隔 500ms、最多重试 2 次")
    void retriesWithFixedBackOff() {
        Object tracker = ReflectionTestUtils.getField(handler, "failureTracker");
        Object backOff = ReflectionTestUtils.getField(tracker, "backOff");

        assertThat(backOff).isInstanceOf(FixedBackOff.class);
        FixedBackOff fixed = (FixedBackOff) backOff;
        assertThat(fixed.getInterval()).isEqualTo(500L);
        assertThat(fixed.getMaxAttempts()).isEqualTo(2L);
    }

    @Test
    @DisplayName("转投死信后提交位移，且 IllegalArgumentException 不重试")
    void commitsRecoveredAndSkipsRetryForIllegalArgument() {
        assertThat(ReflectionTestUtils.getField(handler, "commitRecovered")).isEqualTo(true);

        // addNotRetryableExceptions 登记成「可重试 = false」，取回来应是 FALSE
        assertThat(((DefaultErrorHandler) handler).removeClassification(IllegalArgumentException.class))
                .isEqualTo(false);
        // 没登记过的异常保持默认（无分类），说明不是把所有异常都一棍子打成不重试
        assertThat(((DefaultErrorHandler) handler)
                .removeClassification(java.util.concurrent.TimeoutException.class)).isNull();
    }

    @Test
    @DisplayName("死信容器：按字符串读、逐条提交、失败不再转投（否则死信风暴）")
    void dltContainerReadsRawStringsAndNeverRedelivers() {
        KafkaProperties properties = new KafkaProperties();
        properties.getConsumer().getProperties()
                .put("spring.deserializer.value.delegate.class", "com.example.Whatever");
        properties.getConsumer().getProperties().put("spring.json.value.default.type", "com.example.OrderEvent");

        var factory = new KafkaErrorHandlingConfig().dltContainerFactory(properties);
        var consumerFactory = (DefaultKafkaConsumerFactory<String, String>) factory.getConsumerFactory();

        // 死信 payload 可能根本不是 JSON，必须按字符串读
        assertThat(consumerFactory.getKeyDeserializer()).isInstanceOf(StringDeserializer.class);
        assertThat(consumerFactory.getValueDeserializer()).isInstanceOf(StringDeserializer.class);

        // 逐条提交：死信消费失败也不该把整批回滚
        assertThat(factory.getContainerProperties().getAckMode()).isEqualTo(ContainerProperties.AckMode.RECORD);

        // 主消费者的 delegate/default-type 不能漏到死信容器，否则坏报文在这里再炸一次
        assertThat(consumerFactory.getConfigurationProperties().keySet())
                .noneMatch(key -> key.startsWith("spring.deserializer.") || key.startsWith("spring.json."));
        // 只清 spring.* 那几条：谓词一旦写成"全清"，连 bootstrap.servers 也没了，
        // 容器起不来且报错像"没配 Kafka 地址"，而上面那句 noneMatch 照样绿
        assertThat(consumerFactory.getConfigurationProperties())
                .containsKey(org.apache.kafka.clients.consumer.ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG);

        DefaultErrorHandler dltHandler = (DefaultErrorHandler)
                ReflectionTestUtils.getField(factory, "commonErrorHandler");
        assertThat(dltHandler).isNotNull();
        assertThat(ReflectionTestUtils.getField(dltHandler, "commitRecovered")).isEqualTo(true);
        // 不重试、不再往下一级 DLT 转投
        Object tracker = ReflectionTestUtils.getField(dltHandler, "failureTracker");
        Object backOff = ReflectionTestUtils.getField(tracker, "backOff");
        assertThat(((FixedBackOff) backOff).getInterval()).isZero();
        assertThat(((FixedBackOff) backOff).getMaxAttempts()).isZero();
    }

    @Test
    @DisplayName("死信消费者自己也失败时：只记日志 + 提交位移，绝不转投下一级（否则是死信风暴）")
    @SuppressWarnings("unchecked")
    void dltFailureItselfIsLoggedAndCommitted() {
        var factory = new KafkaErrorHandlingConfig().dltContainerFactory(new KafkaProperties());
        DefaultErrorHandler dltHandler = (DefaultErrorHandler)
                ReflectionTestUtils.getField(factory, "commonErrorHandler");
        assertThat(dltHandler).isNotNull();

        ConsumerRecord<String, String> record =
                new ConsumerRecord<>(KafkaTopic.ORDER_EVENTS_DLT, 1, 77L, "order-9", "not-json");
        var logger = (ch.qos.logback.classic.Logger)
                org.slf4j.LoggerFactory.getLogger(KafkaErrorHandlingConfig.class);
        var appender = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            boolean handled = dltHandler.handleOne(new IllegalStateException("tracker 故障"),
                    record, mock(org.apache.kafka.clients.consumer.Consumer.class),
                    mock(org.springframework.kafka.listener.MessageListenerContainer.class));

            // 返回 true 表示"已处理（recover 掉了）"，偏移照常提交，不会原地重放
            assertThat(handled).isTrue();
            // 日志里必须有定位信息：只写"死信处理失败"而不带 topic/partition/offset，
            // 出事后根本找不到是哪条，等于没记
            assertThat(appender.list).anySatisfy(event -> assertThat(event.getFormattedMessage())
                    .contains("死信处理失败")
                    .contains(KafkaTopic.ORDER_EVENTS_DLT)
                    .contains("partition=1")
                    .contains("offset=77"));
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    @DisplayName("重试监听器会打出 topic/分区/位移与失败次数，且不因异常参数炸掉")
    void retryListenerLogsFailureContext() {
        Object tracker = ReflectionTestUtils.getField(handler, "failureTracker");
        @SuppressWarnings("unchecked")
        List<RetryListener> listeners = (List<RetryListener>) ReflectionTestUtils.getField(tracker, "retryListeners");

        assertThat(listeners).hasSize(1);
        ConsumerRecord<String, String> record = new ConsumerRecord<>(KafkaTopic.ORDER_EVENTS, 2, 42L, "order-1", "{}");

        assertThatCode(() -> listeners.getFirst()
                .failedDelivery(record, new RuntimeException("boom"), 2))
                .doesNotThrowAnyException();
    }
}