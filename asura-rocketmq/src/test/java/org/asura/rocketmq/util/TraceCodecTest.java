package org.asura.rocketmq.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import org.apache.rocketmq.common.message.MessageExt;
import org.asura.rocketmq.domain.ParcelTrace;
import org.asura.rocketmq.domain.TraceStatus;
import org.asura.rocketmq.exception.TraceDecodeException;
import org.asura.rocketmq.exception.TraceEncodeException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import org.asura.rocketmq.MessageTags;

/**
 * 编解码是消息链路上唯一「看不见」的一环：发出去的是 JSON 对象，收回来的是 byte[]，
 * 这里验证往返一致，以及脏 body 会给出可识别的异常而不是随机的 NPE。
 */
class TraceCodecTest {

    private final TraceCodec codec = new TraceCodec(new ObjectMapper());

    private static MessageExt message(byte[] body) {
        MessageExt message = new MessageExt();
        message.setBody(body);
        message.setMsgId("MSG-1");
        message.setTags(MessageTags.TRACE);
        return message;
    }

    @Test
    @DisplayName("编码再解码得到同一条轨迹")
    void shouldRoundTrip() {
        ParcelTrace trace = new ParcelTrace("WB-1", 3, TraceStatus.IN_TRANSIT, "南阳中转场", 1_700_000_000_123L);

        ParcelTrace decoded = codec.decode(message(codec.encode(trace)));

        assertThat(decoded).isEqualTo(trace);
    }

    @Test
    @DisplayName("编码结果是 JSON，字段名与 record 组件一致")
    void shouldEncodeAsJson() {
        ParcelTrace trace = new ParcelTrace("WB-1", 1, TraceStatus.PICKED_UP, "南阳", 1_700_000_000_000L);

        String json = new String(codec.encode(trace), StandardCharsets.UTF_8);

        assertThat(json).contains("\"waybillNo\":\"WB-1\"").contains("\"status\":\"PICKED_UP\"");
    }

    @Test
    @DisplayName("非法 body 抛 TraceDecodeException，带 msgId 便于定位")
    void shouldRejectBrokenBody() {
        MessageExt broken = message("not-a-json".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> codec.decode(broken))
                .isInstanceOf(TraceDecodeException.class)
                .hasMessageContaining("MSG-1");
    }

    @Test
    @DisplayName("字段缺失的 JSON 也抛 TraceDecodeException（record 构造器校验会拦下）")
    void shouldRejectIncompleteJson() {
        MessageExt incomplete = message("{\"waybillNo\":\"WB-1\"}".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> codec.decode(incomplete)).isInstanceOf(TraceDecodeException.class);
    }

    @Test
    @DisplayName("序列化失败抛 TraceEncodeException，带运单号")
    void shouldWrapEncodeFailure() {
        ObjectMapper failing = mock(ObjectMapper.class);
        when(failing.writeValueAsBytes(any()))
                .thenThrow(JacksonException.wrapWithPath(new RuntimeException("boom"), (Object) "trace", "sequence"));
        TraceCodec broken = new TraceCodec(failing);

        assertThatThrownBy(() -> broken.encode(
                new ParcelTrace("WB-1", 1, TraceStatus.PICKED_UP, "南阳", 1_700_000_000_000L)))
                .isInstanceOf(TraceEncodeException.class)
                .hasMessageContaining("WB-1");
    }

    @Test
    @DisplayName("tag 不是 TRACE 也能解码：body 与 tag 是两条独立的信道")
    void decodesRegardlessOfTag() {
        ParcelTrace trace = new ParcelTrace("WB-1", 2, TraceStatus.EXCEPTION, "南阳", 1_700_000_000_000L);
        MessageExt alert = message(codec.encode(trace));
        alert.setTags(MessageTags.ALERT);

        assertThat(codec.decode(alert)).isEqualTo(trace);
    }
}