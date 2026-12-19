package org.asura.netty.server;

import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.MessageToMessageDecoder;
import lombok.extern.slf4j.Slf4j;
import org.asura.netty.dto.UserMessage;
import org.asura.netty.utils.JsonUtils;

import java.util.List;

/**
 * 把 JSON 字符串解成 {@link UserMessage}，一次。
 *
 * <p>原来这一步塞在三个 handler 的 {@code acceptInboundMessage} 里，同一份报文被解析三遍，
 * 而且报文不合法时直接抛 {@code RuntimeException}——异常沿着 pipeline 传下去，
 * 后面的 handler 一个都收不到，看起来像"路由没生效"。
 * 现在解析失败就是丢弃并记一条 warn，责任链继续正常工作。
 */
@Slf4j
public class JsonMessageDecoder extends MessageToMessageDecoder<String> {

    @Override
    protected void decode(ChannelHandlerContext ctx, String json, List<Object> out) {
        try {
            UserMessage message = JsonUtils.fromJson(json, UserMessage.class);
            if (message.name() == null || message.name().isBlank()) {
                log.warn("消息缺少 name 字段，丢弃：{}", json);
                return;
            }
            out.add(message);
        } catch (IllegalArgumentException e) {
            log.warn("非法消息，丢弃：{}", json, e);
        }
    }
}