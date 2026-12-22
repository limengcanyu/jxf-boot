package org.asura.netty.client;

import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.channel.socket.SocketChannel;
import io.netty.handler.codec.LineBasedFrameDecoder;
import io.netty.handler.codec.string.LineEncoder;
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
    @DisplayName("五个 handler 按 切帧 → 解码 → 编码 → 换行 → 回包处理 注册")
    void registersHandlersInOrder() {
        EmbeddedChannel channel = clientPipeline();

        assertThat(handlerTypes(channel.pipeline())).containsExactly(
                LineBasedFrameDecoder.class, StringDecoder.class, StringEncoder.class, LineEncoder.class,
                NettyClientHandler.class);
    }

    @Test
    @DisplayName("回包进 pipeline 后交给等待者，字符串编解码都在链上")
    void replyReachesHandler() {
        EmbeddedChannel channel = clientPipeline();
        java.util.concurrent.CompletableFuture<String> pending = new java.util.concurrent.CompletableFuture<>();
        channel.attr(NettyClientHandler.PENDING_REPLY).set(pending);

        channel.writeInbound(Unpooled.copiedBuffer("{\"name\":\"张三\"}\n", java.nio.charset.StandardCharsets.UTF_8));

        assertThat(pending).isCompletedWithValue("{\"name\":\"张三\"}");
        channel.finish();
    }

    @Test
    @DisplayName("回包粘在一起时按行切开：第一条交给等待者，多余的忽略而不是拼成脏字符串")
    void gluedRepliesAreSplit() {
        EmbeddedChannel channel = clientPipeline();
        java.util.concurrent.CompletableFuture<String> pending = new java.util.concurrent.CompletableFuture<>();
        channel.attr(NettyClientHandler.PENDING_REPLY).set(pending);

        channel.writeInbound(Unpooled.copiedBuffer("{\"a\":1}\n{\"b\":2}\n",
                java.nio.charset.StandardCharsets.UTF_8));

        // 修之前整段会被当成一条回包塞进来：调用方拿到的是 {"a":1}{"b":2}，JSON 都解析不了
        assertThat(pending).isCompletedWithValue("{\"a\":1}");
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