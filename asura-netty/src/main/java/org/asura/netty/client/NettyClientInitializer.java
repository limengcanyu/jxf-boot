package org.asura.netty.client;

import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.socket.SocketChannel;
import io.netty.handler.codec.LineBasedFrameDecoder;
import io.netty.handler.codec.string.LineEncoder;
import io.netty.handler.codec.string.LineSeparator;
import io.netty.handler.codec.string.StringDecoder;
import io.netty.handler.codec.string.StringEncoder;
import org.asura.netty.server.NettyServerInitializer;

import java.nio.charset.StandardCharsets;

/**
 * 客户端 pipeline：帧切分 → 字符串编解码 → 回包处理。
 *
 * <p>原来那句注释"若添加多个 handler，只会第一个有效"是错的——pipeline 里每个 handler
 * 都会收到消息，只是 {@code SimpleChannelInboundHandler} 处理完不会自动往后传。
 * 服务端那三个 handler 靠 {@code acceptInboundMessage} 走责任链，客户端这里只有一个，不需要。
 *
 * <p>帧解码器在客户端同样必需：服务端回包也可能粘在一起（一次问答里连续回多条时），
 * 也可能被 TCP 拆开。少了它，回包会变成{@code {..}{..}} 这样一段字符串塞给
 * {@link NettyClientHandler}，调用方拿到的是拼接过的脏数据。
 */
public class NettyClientInitializer extends ChannelInitializer<SocketChannel> {

    @Override
    protected void initChannel(SocketChannel ch) {
        ChannelPipeline pipeline = ch.pipeline();
        // 上限与服务端保持一致（NettyServerInitializer.MAX_FRAME_LENGTH），两端协议必须对称
        pipeline.addLast(new LineBasedFrameDecoder(NettyServerInitializer.MAX_FRAME_LENGTH, true, true));
        pipeline.addLast(new StringDecoder(StandardCharsets.UTF_8));
        pipeline.addLast(new StringEncoder(StandardCharsets.UTF_8));
        pipeline.addLast(new LineEncoder(LineSeparator.UNIX));
        pipeline.addLast(new NettyClientHandler());
    }
}