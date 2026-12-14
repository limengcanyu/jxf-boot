package org.asura.rocketmq.listener;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.rocketmq.client.consumer.listener.ConsumeOrderlyContext;
import org.apache.rocketmq.client.consumer.listener.ConsumeOrderlyStatus;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.common.message.MessageQueue;
import org.asura.rocketmq.domain.ParcelTrace;
import org.asura.rocketmq.domain.TraceStatus;
import org.asura.rocketmq.exception.TraceDecodeException;
import org.asura.rocketmq.service.TraceProjection;
import org.asura.rocketmq.util.TraceCodec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 顺序消费者的返回值就是"这条消息命运"的开关，选错一个枚举值后果很不一样：
 *
 * <ul>
 *   <li>处理失败却返回 {@code SUCCESS} → 消息被吞，队列继续往后走，轨迹永远丢；</li>
 *   <li>毒消息却返回 {@code SUSPEND} → 整条队列卡在这一条上，后面全部堵死。</li>
 * </ul>
 */
class ParcelTraceListenerTest {

    private final TraceCodec codec = mock(TraceCodec.class);

    private final TraceProjection projection = mock(TraceProjection.class);

    private final ParcelTraceListener listener = new ParcelTraceListener(codec, projection);

    private final ConsumeOrderlyContext context = new ConsumeOrderlyContext(new MessageQueue("t", "b", 0));

    @Test
    @DisplayName("新轨迹入时间线 → SUCCESS")
    void acceptsNewTrace() {
        ParcelTrace trace = trace("WB-1", 1);
        when(codec.decode(any())).thenReturn(trace);
        when(projection.apply(trace)).thenReturn(true);

        assertThat(listener.consumeMessage(List.of(message("MSG-1")), context))
                .isEqualTo(ConsumeOrderlyStatus.SUCCESS);
        verify(projection).apply(trace);
    }

    @Test
    @DisplayName("重复轨迹（序号不新）也算处理成功，不能让 broker 一直重投")
    void duplicateIsStillSuccess() {
        when(codec.decode(any())).thenReturn(trace("WB-1", 1));
        when(projection.apply(any())).thenReturn(false);

        assertThat(listener.consumeMessage(List.of(message("MSG-1")), context))
                .isEqualTo(ConsumeOrderlyStatus.SUCCESS);
    }

    @Test
    @DisplayName("毒消息（body 解析不出来）跳过继续，不能挂起整条队列")
    void poisonMessageIsSkipped() {
        when(codec.decode(any())).thenThrow(new TraceDecodeException("坏消息", new RuntimeException("bad")));

        assertThat(listener.consumeMessage(List.of(message("MSG-1")), context))
                .isEqualTo(ConsumeOrderlyStatus.SUCCESS);
        verify(projection, never()).apply(any());
    }

    @Test
    @DisplayName("业务侧临时失败 → 挂起当前队列稍后重试，不能返回 SUCCESS 把消息吞掉")
    void runtimeFailureSuspendsQueue() {
        when(codec.decode(any())).thenReturn(trace("WB-1", 1));
        when(projection.apply(any())).thenThrow(new IllegalStateException("时间线写入失败"));

        assertThat(listener.consumeMessage(List.of(message("MSG-1")), context))
                .isEqualTo(ConsumeOrderlyStatus.SUSPEND_CURRENT_QUEUE_A_MOMENT);
    }

    @Test
    @DisplayName("一批多条：前一条毒消息不影响后一条")
    void continuesAfterPoisonMessage() {
        ParcelTrace healthy = trace("WB-2", 5);
        when(codec.decode(any()))
                .thenThrow(new TraceDecodeException("坏消息", new RuntimeException("bad")))
                .thenReturn(healthy);
        when(projection.apply(healthy)).thenReturn(true);

        assertThat(listener.consumeMessage(List.of(message("BAD"), message("MSG-2")), context))
                .isEqualTo(ConsumeOrderlyStatus.SUCCESS);
        verify(projection).apply(healthy);
    }

    private static ParcelTrace trace(String waybillNo, int sequence) {
        return new ParcelTrace(waybillNo, sequence, TraceStatus.IN_TRANSIT, "南阳中转场", 1_700_000_000_000L);
    }

    private static MessageExt message(String msgId) {
        MessageExt message = new MessageExt();
        message.setBody("{}".getBytes(StandardCharsets.UTF_8));
        message.setMsgId(msgId);
        message.setQueueId(0);
        message.setQueueOffset(1L);
        return message;
    }
}