package org.asura.netty.server;

import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.socket.SocketChannel;
import io.netty.handler.codec.LineBasedFrameDecoder;
import io.netty.handler.codec.string.StringDecoder;
import io.netty.handler.codec.string.StringEncoder;
import io.netty.handler.codec.string.LineEncoder;
import io.netty.handler.codec.string.LineSeparator;

import java.nio.charset.StandardCharsets;

/**
 * 服务端 pipeline。
 *
 * <pre>
 * LineBasedFrameDecoder → StringDecoder → StringEncoder → LineEncoder
 *                       → JsonMessageDecoder → NameRouteHandler("张三")
 *                                            → NameRouteHandler("赵四")
 *                                            → NameRouteHandler.fallback()
 * </pre>
 *
 * <p>{@code LineBasedFrameDecoder} 不是可选项。TCP 是字节流，没有"消息边界"这个概念：
 * 客户端连发两条 JSON，服务端可能一次读到 {@code {..}{..}}；一条大 JSON 也可能被拆成两个 TCP 段。
 * 只挂 {@code StringDecoder} 时这两种情况都会出事——粘包时 Jackson 只解析出第一个对象、
 * 第二个被静默忽略（{@code FAIL_ON_TRAILING_TOKENS} 默认 false，连日志都没有）；
 * 拆包时两段都解析失败、各记一条 warn，消息凭空消失。本机 loopback 的小报文几乎总是一包到，
 * 所以示例一直"能跑"。现在协议定死"一条 JSON 一行"，两端都按行切。
 *
 * <p>这三个 handler 的顺序就是路由优先级：前面的先看，不认领就往后传，最后一条兜底。
 * 原来这里是三个各自 60 行、内容 90% 重复的类，改个路由键要改三处。
 */
public class NettyServerInitializer extends ChannelInitializer<SocketChannel> {

    /** 单帧上限 1MB：超过就断开，避免半截报文把缓冲区撑爆。两端必须一致。 */
    public static final int MAX_FRAME_LENGTH = 1024 * 1024;

    @Override
    protected void initChannel(SocketChannel ch) {
        ChannelPipeline pipeline = ch.pipeline();

        // 先切帧再解字符串：顺序反了等于没加
        pipeline.addLast(new LineBasedFrameDecoder(MAX_FRAME_LENGTH, true, true));
        // 显式指定 UTF-8：StringDecoder 的默认值随版本变过，写明白省事
        pipeline.addLast(new StringDecoder(StandardCharsets.UTF_8));
        pipeline.addLast(new StringEncoder(StandardCharsets.UTF_8));
        // 回包也要带换行，否则对端的 LineBasedFrameDecoder 会一直等着，直到连接断开才吐出来
        pipeline.addLast(new LineEncoder(LineSeparator.UNIX));
        pipeline.addLast(new JsonMessageDecoder());

        pipeline.addLast(new NameRouteHandler("张三"));
        pipeline.addLast(new NameRouteHandler("赵四"));
        pipeline.addLast(NameRouteHandler.fallback());
    }
}