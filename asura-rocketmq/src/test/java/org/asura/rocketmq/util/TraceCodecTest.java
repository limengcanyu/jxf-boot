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
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import org.asura.rocketmq.MessageTags;

/**
 * 编解码是消息链路上唯一「看不见」的一环：发出去的是 JSON 对象，收回来的是 byte[]，
 * 这里验证往返一致，以及脏 body 会给出可识别的异常而不是随机的 NPE。
 */
class TraceCodecTest {

    /**
     * 与容器里那份配置对齐：{@code application.yml} 开了 {@code fail-on-unknown-properties}，
     * 裸 {@code new ObjectMapper()} 是关的——用它测，「编码多写一个字段、解码就不认」这类
     * 往返断裂永远测不出来（4.6.134 的 IT 超时就是这么漏掉的）。
     */
    private final TraceCodec codec = new TraceCodec(
            JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build());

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

        assertThat(json).contains("\"waybillNo\":\"WB-1\"").contains("\"status\":\"PICKED_UP\"")
                // 派生方法 isTerminal()/isAlerting() 是给 Java 用的视图，不能进线上格式：
                // 一旦写出去，开了 fail-on-unknown-properties 的消费端就解不回来。
                .doesNotContain("\"alerting\"").doesNotContain("\"terminal\"");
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