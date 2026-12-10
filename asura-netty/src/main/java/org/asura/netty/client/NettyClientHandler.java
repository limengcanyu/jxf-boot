package org.asura.netty.client;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.util.AttributeKey;
import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.CompletableFuture;

/**
 * 客户端收到回包后，把它交给"正在等这条回包的人"。
 *
 * <p>原实现只打了一行 debug 日志——所以 HTTP 接口从头到尾拿不到服务端返回了什么，
 * 只能无条件回一句"发送消息成功"。这就是为什么长连接断开之后，接口还在报成功。
 *
 * <p>现在用 {@link AttributeKey} 在 channel 上挂一个 future，发送方等它完成。
 */
@Slf4j
public class NettyClientHandler extends SimpleChannelInboundHandler<String> {

    /** 当前 channel 上等待回包的 future。同一条连接上串行发送，所以一个就够了。 */
    public static final AttributeKey<CompletableFuture<String>> PENDING_REPLY =
            AttributeKey.valueOf("netty.pendingReply");

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, String reply) {
        CompletableFuture<String> pending = ctx.channel().attr(PENDING_REPLY).getAndSet(null);
        if (pending == null) {
            log.debug("收到一条没有等待者的回包，忽略：{}", reply);
            return;
        }
        pending.complete(reply);
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) {
        // 服务端处理完就关连接，这对示例协议来说是正常行为；
        // 但如果有请求还在等回包，必须让它失败，不能让它一直挂着。
        CompletableFuture<String> pending = ctx.channel().attr(PENDING_REPLY).getAndSet(null);
        if (pending != null) {
            pending.completeExceptionally(new IllegalStateException("服务端已关闭连接，未收到回包"));
        }
        log.debug("与服务端的连接已断开：{}", ctx.channel().remoteAddress());
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        CompletableFuture<String> pending = ctx.channel().attr(PENDING_REPLY).getAndSet(null);
        if (pending != null) {
            pending.completeExceptionally(cause);
        }
        log.warn("连接异常，关闭：{}", ctx.channel().remoteAddress(), cause);
        ctx.close();
    }
}