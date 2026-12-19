package org.asura.netty.server;

import io.netty.channel.embedded.EmbeddedChannel;
import org.asura.netty.dto.UserMessage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 解码器把"解析失败"和"缺 name"都处理成丢弃 + warn，而不是抛异常。
 * 抛异常的下场是：一条脏报文打断整条 pipeline，后面的 handler 一个都收不到，
 * 看起来像"路由没生效"——这是整改前的真实故障。
 */
@DisplayName("JsonMessageDecoder：解析失败只丢弃")
class JsonMessageDecoderTest {

    @Test
    @DisplayName("合法报文解成 UserMessage 交给后面的 handler")
    void decodesValidMessage() {
        EmbeddedChannel channel = new EmbeddedChannel(new JsonMessageDecoder());

        channel.writeInbound("{\"name\":\"张三\",\"age\":21}");

        UserMessage decoded = channel.readInbound();
        assertThat(decoded).isEqualTo(new UserMessage("张三", 21));
        channel.finish();
    }

    @Test
    @DisplayName("非法 JSON 丢弃、不抛异常，连接还能继续用")
    void dropsInvalidJson() {
        EmbeddedChannel channel = new EmbeddedChannel(new JsonMessageDecoder());

        channel.writeInbound("not-a-json");

        Object dropped = channel.readInbound();
        assertThat(dropped).isNull();
        assertThat(channel.isActive()).isTrue();
        channel.finish();
    }

    @Test
    @DisplayName("缺 name 或 name 全空白同样丢弃（否则会路由不到任何 handler，只能等超时）")
    void dropsBlankName() {
        EmbeddedChannel channel = new EmbeddedChannel(new JsonMessageDecoder());

        channel.writeInbound("{\"age\":21}");
        channel.writeInbound("{\"name\":\"   \",\"age\":21}");

        Object missing = channel.readInbound();
        Object blank = channel.readInbound();
        assertThat(missing).isNull();
        assertThat(blank).isNull();
        channel.finish();
    }

}