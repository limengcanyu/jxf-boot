package org.asura.rocketmq.listener;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyContext;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.common.message.MessageQueue;
import org.asura.rocketmq.MessageTags;
import org.asura.rocketmq.domain.AlertKind;
import org.asura.rocketmq.domain.ParcelTrace;
import org.asura.rocketmq.domain.ReceivedAlert;
import org.asura.rocketmq.domain.TraceStatus;
import org.asura.rocketmq.service.AlertInbox;
import org.asura.rocketmq.util.TraceCodec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * 一个监听器收两个标签（{@code ALERT || REMINDER}），所以 tag 必须真的参与分流；
 * 订阅表达式写错（比如写成 {@code "TRACE*"}）时消费者一条也收不到，接口却全是 202。
 */
class ParcelAlertListenerTest {

    private final TraceCodec codec = mock(TraceCodec.class);

    private final AlertInbox inbox = mock(AlertInbox.class);

    private final ParcelAlertListener listener = new ParcelAlertListener(codec, inbox);

    private final ConsumeConcurrentlyContext context = new ConsumeConcurrentlyContext(new MessageQueue("t", "b", 0));

    @Test
    @DisplayName("tag=ALERT 记成异常告警")
    void recordsAlert() {
        ParcelTrace trace = trace(TraceStatus.EXCEPTION);
        when(codec.decode(any())).thenReturn(trace);

        assertThat(listener.consumeMessage(List.of(message("MSG-1", MessageTags.ALERT)), context))
                .isEqualTo(ConsumeConcurrentlyStatus.CONSUME_SUCCESS);

        ArgumentCaptor<ReceivedAlert> alert = ArgumentCaptor.forClass(ReceivedAlert.class);
        verify(inbox).record(alert.capture());
        assertThat(alert.getValue().kind()).isEqualTo(AlertKind.ALERT);
        assertThat(alert.getValue().waybillNo()).isEqualTo("WB-1");
        assertThat(alert.getValue().message()).isEqualTo("EXCEPTION @南阳中转场 (#3)");
        assertThat(alert.getValue().msgId()).isEqualTo("MSG-1");
    }

    @Test
    @DisplayName("tag=REMINDER 记成超时提醒，同一个监听器分流")
    void recordsReminder() {
        when(codec.decode(any())).thenReturn(trace(TraceStatus.IN_TRANSIT));

        listener.consumeMessage(List.of(message("MSG-2", MessageTags.REMINDER)), context);

        ArgumentCaptor<ReceivedAlert> alert = ArgumentCaptor.forClass(ReceivedAlert.class);
        verify(inbox).record(alert.capture());
        assertThat(alert.getValue().kind()).isEqualTo(AlertKind.REMINDER);
    }

    @Test
    @DisplayName("下次重投延迟压到 10 秒级，别按默认退避表一秒秒涨")
    void setsResendDelayLevel() {
        when(codec.decode(any())).thenReturn(trace(TraceStatus.IN_TRANSIT));

        listener.consumeMessage(List.of(message("MSG-1", MessageTags.ALERT)), context);

        assertThat(context.getDelayLevelWhenNextConsume()).isEqualTo(3);
    }

    @Test
    @DisplayName("tag 不在枚举里 → 重投，不能当成功吞掉")
    void unknownTagIsRetried() {
        assertThat(listener.consumeMessage(List.of(message("MSG-1", "TRACE")), context))
                .isEqualTo(ConsumeConcurrentlyStatus.RECONSUME_LATER);
        verify(inbox, never()).record(any());
    }

    @Test
    @DisplayName("body 解析失败 → 重投（并发消费有死信兜底，不必自己跳过）")
    void decodeFailureIsRetried() {
        when(codec.decode(any())).thenThrow(new IllegalStateException("坏消息"));

        assertThat(listener.consumeMessage(List.of(message("MSG-1", MessageTags.ALERT)), context))
                .isEqualTo(ConsumeConcurrentlyStatus.RECONSUME_LATER);
    }

    @Test
    @DisplayName("订阅表达式固定为 ALERT || REMINDER，写错就收不到告警")
    void subscriptionExpression() {
        assertThat(ParcelAlertListener.subscription()).isEqualTo("ALERT || REMINDER");
        assertThat(MessageTags.ALERT_SUBSCRIPTION).isEqualTo(ParcelAlertListener.subscription());
    }

    private static ParcelTrace trace(TraceStatus status) {
        return new ParcelTrace("WB-1", 3, status, "南阳中转场", 1_700_000_000_000L);
    }

    private static MessageExt message(String msgId, String tag) {
        MessageExt message = new MessageExt();
        message.setBody("{}".getBytes(StandardCharsets.UTF_8));
        message.setMsgId(msgId);
        message.setTags(tag);
        message.setBornTimestamp(1_699_999_999_000L);
        return message;
    }
}