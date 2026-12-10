package org.asura.netty.client;

import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.socket.SocketChannel;
import io.netty.handler.codec.string.StringDecoder;
import io.netty.handler.codec.string.StringEncoder;

import java.nio.charset.StandardCharsets;

/**
 * 客户端 pipeline：字符串编解码 + 回包处理。
 *
 * <p>原来那句注释"若添加多个 handler，只会第一个有效"是错的——pipeline 里每个 handler
 * 都会收到消息，只是 {@code SimpleChannelInboundHandler} 处理完不会自动往后传。
 * 服务端那三个 handler 靠 {@code acceptInboundMessage} 走责任链，客户端这里只有一个，不需要。
 */
public class NettyClientInitializer extends ChannelInitializer<SocketChannel> {

    @Override
    protected void initChannel(SocketChannel ch) {
        ChannelPipeline pipeline = ch.pipeline();
        pipeline.addLast(new StringDecoder(StandardCharsets.UTF_8));
        pipeline.addLast(new StringEncoder(StandardCharsets.UTF_8));
        pipeline.addLast(new NettyClientHandler());
    }
}