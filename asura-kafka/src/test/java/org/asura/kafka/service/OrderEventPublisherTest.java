package org.asura.kafka.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.asura.kafka.config.AsuraKafkaProperties;
import org.asura.kafka.config.KafkaTopic;
import org.asura.kafka.domain.OrderEvent;
import org.asura.kafka.exception.OrderEventPublishException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

/**
 * 发送并等待确认。
 *
 * <p>这里测的核心是"异步发送必须取结果"：三种失败都要变成
 * {@link OrderEventPublishException}，否则调用方会以为下单成功了。
 */
class OrderEventPublisherTest {

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, OrderEvent> kafkaTemplate = mock(KafkaTemplate.class);

    private final OrderEventPublisher publisher =
            new OrderEventPublisher(kafkaTemplate, new AsuraKafkaProperties(Duration.ofSeconds(2)));

    private final OrderEvent event =
            new OrderEvent("o-1", "机械键盘", 2, new BigDecimal("599.00"));

    @SuppressWarnings("unchecked")
    private CompletableFuture<SendResult<String, OrderEvent>> future() {
        return mock(CompletableFuture.class);
    }

    @Test
    @DisplayName("成功：以 orderId 为 key 发到订单 topic，并读取分区与位移")
    void publishSendsWithOrderIdAsKey() throws Exception {
        CompletableFuture<SendResult<String, OrderEvent>> future = future();
        SendResult<String, OrderEvent> sendResult = mock(SendResult.class);
        RecordMetadata metadata = mock(RecordMetadata.class);
        when(metadata.partition()).thenReturn(2);
        when(metadata.offset()).thenReturn(42L);
        when(sendResult.getRecordMetadata()).thenReturn(metadata);
        when(future.get(2_000L, java.util.concurrent.TimeUnit.MILLISECONDS))
                .thenReturn(sendResult);
        when(kafkaTemplate.send(eq(KafkaTopic.ORDER_EVENTS), eq("o-1"), any(OrderEvent.class)))
                .thenReturn(future);

        publisher.publish(event);

        // 没有异常即为成功；分区/位移只用于日志
    }

    @Test
    @DisplayName("等确认超时 → OrderEventPublishException，cause 是 TimeoutException")
    void timeoutBecomesPublishException() throws Exception {
        CompletableFuture<SendResult<String, OrderEvent>> future = future();
        when(future.get(2_000L, java.util.concurrent.TimeUnit.MILLISECONDS))
                .thenThrow(new TimeoutException());
        when(kafkaTemplate.send(any(), any(), any())).thenReturn(future);

        assertThatThrownBy(() -> publisher.publish(event))
                .isInstanceOf(OrderEventPublishException.class)
                .hasMessageContaining("超时")
                .hasCauseInstanceOf(TimeoutException.class);
    }

    @Test
    @DisplayName("写入失败 → OrderEventPublishException，cause 取 ExecutionException 的内层原因")
    void executionFailureUnwrapsCause() throws Exception {
        CompletableFuture<SendResult<String, OrderEvent>> future = future();
        RuntimeException brokerError = new RuntimeException("broker 不可用");
        when(future.get(2_000L, java.util.concurrent.TimeUnit.MILLISECONDS))
                .thenThrow(new ExecutionException(brokerError));
        when(kafkaTemplate.send(any(), any(), any())).thenReturn(future);

        assertThatThrownBy(() -> publisher.publish(event))
                .isInstanceOf(OrderEventPublishException.class)
                .hasMessageContaining("写入 Kafka 失败")
                .hasCause(brokerError);
    }

    @Test
    @DisplayName("broker 不可达时 send() 同步抛 KafkaException → 仍是 OrderEventPublishException，cause 取内层")
    void synchronousKafkaExceptionBecomesPublishException() {
        org.apache.kafka.common.errors.TimeoutException inner =
                new org.apache.kafka.common.errors.TimeoutException("Topic not present in metadata after 5000 ms");
        when(kafkaTemplate.send(any(), any(), any()))
                .thenThrow(new org.springframework.kafka.KafkaException("Send failed", inner));

        assertThatThrownBy(() -> publisher.publish(event))
                .isInstanceOf(OrderEventPublishException.class)
                .hasMessageContaining("写入 Kafka 失败")
                .hasCause(inner);
    }

    @Test
    @DisplayName("KafkaException 没带 cause 时自己当 cause，不能抛 NPE")
    void synchronousKafkaExceptionWithoutCause() {
        when(kafkaTemplate.send(any(), any(), any()))
                .thenThrow(new org.springframework.kafka.KafkaException("Send failed"));

        assertThatThrownBy(() -> publisher.publish(event))
                .isInstanceOf(OrderEventPublishException.class)
                .hasMessageContaining("写入 Kafka 失败")
                .hasCauseInstanceOf(org.springframework.kafka.KafkaException.class);
    }

    @Test
    @DisplayName("等待被中断 → 恢复中断标记再抛，不能把线程状态吞掉")
    void interruptRestoresFlag() throws Exception {
        CompletableFuture<SendResult<String, OrderEvent>> future = future();
        when(future.get(2_000L, java.util.concurrent.TimeUnit.MILLISECONDS))
                .thenThrow(new InterruptedException());
        when(kafkaTemplate.send(any(), any(), any())).thenReturn(future);
        Thread.interrupted();

        assertThatThrownBy(() -> publisher.publish(event))
                .isInstanceOf(OrderEventPublishException.class)
                .hasMessageContaining("中断");

        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        Thread.interrupted();
    }
}