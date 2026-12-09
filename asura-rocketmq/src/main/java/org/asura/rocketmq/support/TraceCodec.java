package org.asura.rocketmq.support;

import org.apache.rocketmq.common.message.MessageExt;
import org.asura.rocketmq.domain.ParcelTrace;
import org.asura.rocketmq.support.exception.TraceDecodeException;
import org.asura.rocketmq.support.exception.TraceEncodeException;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * 轨迹与消息体之间的编解码。
 *
 * <p>RocketMQ 客户端不管序列化，body 就是 {@code byte[]}。这里统一用 Spring 容器里那个
 * Jackson 3 的 {@link ObjectMapper}，而不是各处 {@code new ObjectMapper()}：
 * 容器里的实例已经注册了 JavaTime 等模块，服务端与消费端用同一份配置才不会出现
 * 「发得出去、解不出来」。</p>
 */
@Component
public class TraceCodec {

    private final ObjectMapper objectMapper;

    public TraceCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public byte[] encode(ParcelTrace trace) {
        try {
            return objectMapper.writeValueAsBytes(trace);
        } catch (JacksonException e) {
            throw new TraceEncodeException("轨迹序列化失败: waybillNo=" + trace.waybillNo(), e);
        }
    }

    public ParcelTrace decode(MessageExt message) {
        try {
            return objectMapper.readValue(message.getBody(), ParcelTrace.class);
        } catch (JacksonException e) {
            throw new TraceDecodeException("轨迹消息无法解析: msgId=" + message.getMsgId(), e);
        }
    }
}
