package org.asura.netty.server;

import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.socket.SocketChannel;
import io.netty.handler.codec.string.StringDecoder;
import io.netty.handler.codec.string.StringEncoder;

import java.nio.charset.StandardCharsets;

/**
 * 服务端 pipeline。
 *
 * <pre>
 * StringDecoder → StringEncoder → JsonMessageDecoder → NameRouteHandler("张三")
 *                                                   → NameRouteHandler("赵四")
 *                                                   → NameRouteHandler.fallback()
 * </pre>
 *
 * <p>这三个 handler 的顺序就是路由优先级：前面的先看，不认领就往后传，最后一条兜底。
 * 原来这里是三个各自 60 行、内容 90% 重复的类，改个路由键要改三处。
 */
public class NettyServerInitializer extends ChannelInitializer<SocketChannel> {

    @Override
    protected void initChannel(SocketChannel ch) {
        ChannelPipeline pipeline = ch.pipeline();

        // 显式指定 UTF-8：StringDecoder 的默认值随版本变过，写明白省事
        pipeline.addLast(new StringDecoder(StandardCharsets.UTF_8));
        pipeline.addLast(new StringEncoder(StandardCharsets.UTF_8));
        pipeline.addLast(new JsonMessageDecoder());

        pipeline.addLast(new NameRouteHandler("张三"));
        pipeline.addLast(new NameRouteHandler("赵四"));
        pipeline.addLast(NameRouteHandler.fallback());
    }
}