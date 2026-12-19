package org.asura.netty.client;

import io.netty.channel.ChannelPipeline;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.channel.socket.SocketChannel;
import io.netty.handler.codec.string.StringDecoder;
import io.netty.handler.codec.string.StringEncoder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 客户端 pipeline 的顺序：解码 → 编码 → 回包处理。
 * 顺序反了或者漏了 {@link NettyClientHandler}，表现是"能发出去但永远等不到回包"。
 *
 * <p>注意：不能把 {@code ChannelInitializer} 直接塞给 {@code EmbeddedChannel} 的构造器——
 * 那条路要求 channel 真正注册成 {@code SocketChannel}，跑不到 {@code initChannel}
 * （实测 pipeline 里只有 tail，断言只会得到"空列表"）。这里直接调 {@code initChannel}，
 * 用 mock 的 {@code SocketChannel} 把真实 pipeline 递进去。
 */
@DisplayName("NettyClientInitializer：客户端 pipeline")
class NettyClientInitializerTest {

    @Test
    @DisplayName("三个 handler 按 解码 → 编码 → 回包处理 注册")
    void registersHandlersInOrder() {
        EmbeddedChannel channel = clientPipeline();

        assertThat(handlerTypes(channel.pipeline())).containsExactly(
                StringDecoder.class, StringEncoder.class, NettyClientHandler.class);
    }

    @Test
    @DisplayName("回包进 pipeline 后交给等待者，字符串编解码都在链上")
    void replyReachesHandler() {
        EmbeddedChannel channel = clientPipeline();
        java.util.concurrent.CompletableFuture<String> pending = new java.util.concurrent.CompletableFuture<>();
        channel.attr(NettyClientHandler.PENDING_REPLY).set(pending);

        channel.writeInbound("{\"name\":\"张三\"}");

        assertThat(pending).isCompletedWithValue("{\"name\":\"张三\"}");
        channel.finish();
    }

    private static EmbeddedChannel clientPipeline() {
        EmbeddedChannel channel = new EmbeddedChannel();
        SocketChannel socket = mock(SocketChannel.class);
        when(socket.pipeline()).thenReturn(channel.pipeline());
        new NettyClientInitializer().initChannel(socket);
        return channel;
    }

    private static List<Class<?>> handlerTypes(ChannelPipeline pipeline) {
        List<Class<?>> types = new ArrayList<>();
        for (String name : pipeline.names()) {
            if (pipeline.get(name) != null) {
                types.add(pipeline.get(name).getClass());
            }
        }
        return types;
    }

}