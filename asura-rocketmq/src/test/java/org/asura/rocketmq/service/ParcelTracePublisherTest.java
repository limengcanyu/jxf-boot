package org.asura.rocketmq.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.apache.rocketmq.client.exception.MQBrokerException;
import org.apache.rocketmq.client.exception.MQClientException;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.MessageQueueSelector;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.common.message.Message;
import org.apache.rocketmq.common.message.MessageQueue;
import org.asura.rocketmq.MessageTags;
import org.asura.rocketmq.config.RocketMqProperties;
import org.asura.rocketmq.domain.ParcelTrace;
import org.asura.rocketmq.domain.PublishReceipt;
import org.asura.rocketmq.domain.TraceStatus;
import org.asura.rocketmq.exception.TracePublishException;
import org.asura.rocketmq.util.TraceCodec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.ObjectMapper;

/**
 * 发送是这套示例里唯一"说成功就要真的成功"的地方。
 *
 * <p>三条语义必须钉死：①只有 {@code SEND_OK} 才算发出去——{@code FLUSH_DISK_TIMEOUT}
 * 这类状态码以前被当成成功，调用方根本不知道消息可能丢；②延迟消息要把级别写进消息头，
 * 否则"提醒"会立刻投递；③任何失败都要变成 {@link TracePublishException}，
 * 带上运单号和 namesrv，否则日志里只剩一句"发送失败"。</p>
 */
class ParcelTracePublisherTest {

    private static final RocketMqProperties PROPERTIES = new RocketMqProperties(
            "127.0.0.1:9876", "producer-g", "trace-topic", "trace-cg", "alert-cg", 3000, 3);

    private final DefaultMQProducer producer = mock(DefaultMQProducer.class);

    private final ParcelTracePublisher publisher =
            new ParcelTracePublisher(producer, PROPERTIES, new TraceCodec(new ObjectMapper()));

    private final ParcelTrace trace = new ParcelTrace("WB-1", 2, TraceStatus.IN_TRANSIT, "南阳中转场", 1_700_000_000_000L);

    @AfterEach
    void clearInterruptFlag() {
        Thread.interrupted();
    }

    @Test
    @DisplayName("SEND_OK 才回执：msgId / queueId / offset 原样带出，计数 +1")
    void publishTraceReturnsReceipt() throws Exception {
        when(producer.send(any(Message.class), any(MessageQueueSelector.class), any(Object.class))).thenReturn(ok());

        PublishReceipt receipt = publisher.publishTrace(trace);

        assertThat(receipt.msgId()).isEqualTo("MSG-1");
        assertThat(receipt.queueId()).isEqualTo(2);
        assertThat(receipt.queueOffset()).isEqualTo(42L);
        assertThat(publisher.publishedCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("消息形态：topic + tag=TRACE + key=运单号，交给按运单号选队列的 selector")
    void publishTraceBuildsMessage() throws Exception {
        when(producer.send(any(Message.class), any(MessageQueueSelector.class), any(Object.class))).thenReturn(ok());
        ArgumentCaptor<Message> message = ArgumentCaptor.forClass(Message.class);
        ArgumentCaptor<Object> arg = ArgumentCaptor.forClass(Object.class);

        publisher.publishTrace(trace);

        verify(producer).send(message.capture(), eq(WaybillQueueSelector.INSTANCE), arg.capture());
        assertThat(message.getValue().getTopic()).isEqualTo("trace-topic");
        assertThat(message.getValue().getTags()).isEqualTo(MessageTags.TRACE);
        assertThat(message.getValue().getKeys()).isEqualTo("WB-1");
        assertThat(message.getValue().getDelayTimeLevel()).isZero();
        assertThat(arg.getValue()).isEqualTo("WB-1");
    }

    @Test
    @DisplayName("告警走 ALERT 标签")
    void publishAlertUsesAlertTag() throws Exception {
        when(producer.send(any(Message.class), any(MessageQueueSelector.class), any(Object.class))).thenReturn(ok());
        ArgumentCaptor<Message> message = ArgumentCaptor.forClass(Message.class);

        // 回执本身也要交代清楚：告警发出去后调用方要拿 msgId 去对账，返回 null 等于发完不知道发没发
        assertThat(publisher.publishAlert(trace).msgId()).isEqualTo("MSG-1");

        verify(producer).send(message.capture(), any(MessageQueueSelector.class), any(Object.class));
        assertThat(message.getValue().getTags()).isEqualTo(MessageTags.ALERT);
    }

    @Test
    @DisplayName("提醒是延迟消息：级别来自配置，不是 0")
    void publishReminderSetsDelayLevel() throws Exception {
        when(producer.send(any(Message.class), any(MessageQueueSelector.class), any(Object.class))).thenReturn(ok());
        ArgumentCaptor<Message> message = ArgumentCaptor.forClass(Message.class);

        assertThat(publisher.publishReminder(trace).msgId()).isEqualTo("MSG-1");

        verify(producer).send(message.capture(), any(MessageQueueSelector.class), any(Object.class));
        assertThat(message.getValue().getTags()).isEqualTo(MessageTags.REMINDER);
        assertThat(message.getValue().getDelayTimeLevel()).isEqualTo(3);
    }

    @Test
    @DisplayName("非 SEND_OK 一律当失败抛出，并带上状态码与运单号")
    void nonSendOkIsFailure() throws Exception {
        when(producer.send(any(Message.class), any(MessageQueueSelector.class), any(Object.class)))
                .thenReturn(new SendResult(SendStatus.FLUSH_DISK_TIMEOUT, "MSG-1", "OFFSET-MSG-1", queue(), 7L));

        assertThatThrownBy(() -> publisher.publishTrace(trace))
                .isInstanceOf(TracePublishException.class)
                .hasMessageContaining("FLUSH_DISK_TIMEOUT")
                .hasMessageContaining("WB-1");

        assertThat(publisher.publishedCount()).as("失败不能计数").isZero();
    }

    @Test
    @DisplayName("broker 不可达：异常里带 tag 和 namesrv，方便直接定位环境")
    void clientExceptionCarriesNamesrv() throws Exception {
        when(producer.send(any(Message.class), any(MessageQueueSelector.class), any(Object.class))).thenThrow(new MQClientException("no route", null));

        assertThatThrownBy(() -> publisher.publishAlert(trace))
                .isInstanceOf(TracePublishException.class)
                .hasMessageContaining("ALERT")
                .hasMessageContaining("127.0.0.1:9876");
    }

    @Test
    @DisplayName("broker 拒绝写入（MQBrokerException）也是发送失败，不是成功")
    void brokerExceptionIsFailure() throws Exception {
        when(producer.send(any(Message.class), any(MessageQueueSelector.class), any(Object.class)))
                .thenThrow(new MQBrokerException(2, "flush disk timeout"));

        assertThatThrownBy(() -> publisher.publishTrace(trace))
                .isInstanceOf(TracePublishException.class)
                .hasMessageContaining("WB-1");
    }

    @Test
    @DisplayName("被中断：抛异常的同时恢复中断标记，让上层知道线程被打断过")
    void interruptRestoresFlag() throws Exception {
        when(producer.send(any(Message.class), any(MessageQueueSelector.class), any(Object.class))).thenThrow(new InterruptedException("stop"));

        assertThatThrownBy(() -> publisher.publishTrace(trace))
                .isInstanceOf(TracePublishException.class)
                .hasMessageContaining("被中断");

        assertThat(Thread.currentThread().isInterrupted()).isTrue();
    }

    @Test
    @DisplayName("resetCounters 清零，便于测试之间互不影响")
    void resetCounters() throws Exception {
        when(producer.send(any(Message.class), any(MessageQueueSelector.class), any(Object.class))).thenReturn(ok());
        publisher.publishTrace(trace);

        publisher.resetCounters();

        assertThat(publisher.publishedCount()).isZero();
    }

    private static SendResult ok() {
        return new SendResult(SendStatus.SEND_OK, "MSG-1", "OFFSET-MSG-1", queue(), 42L);
    }

    private static MessageQueue queue() {
        return new MessageQueue("trace-topic", "broker-a", 2);
    }
}