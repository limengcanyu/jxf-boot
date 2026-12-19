package org.asura.netty.server;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.ReferenceCountUtil;
import org.asura.netty.dto.UserMessage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * 路由 handler 的两个失败面：回写失败要关连接（否则客户端一直等 3 秒超时），
 * 链路异常也要关连接并留下带上下文的 warn。
 *
 * <p>这两条原来分别是 `cause.printStackTrace()` 和"回完就 close"，改完之后语义变了，
 * 必须用测试说明白"什么时候该关、什么时候不该关"。
 */
@DisplayName("NameRouteHandler：回写失败与链路异常")
class NameRouteHandlerFailureTest {

    @Test
    @DisplayName("非 UserMessage 的消息不认领（交给下一个 handler）")
    void rejectsNonUserMessage() {
        assertThat(new NameRouteHandler("张三").acceptInboundMessage("{\"name\":\"张三\"}")).isFalse();
    }

    @Test
    @DisplayName("回写失败就关连接，不留一条半死的连接")
    void closesWhenWriteFails() {
        EmbeddedChannel channel = new EmbeddedChannel(new FailingOutbound(), new NameRouteHandler("张三"));

        channel.writeInbound(new UserMessage("张三", 21));

        assertThat(channel.isOpen()).isFalse();
    }

    @Test
    @DisplayName("链路异常：记 warn 并关闭连接，异常不再往上冒")
    void closesOnException() {
        EmbeddedChannel channel = new EmbeddedChannel(new NameRouteHandler("张三"));

        channel.pipeline().fireExceptionCaught(new IllegalStateException("解码失败"));

        assertThat(channel.isOpen()).isFalse();
        assertThatCode(channel::checkException).doesNotThrowAnyException();
    }

    /** 放在路由 handler 之前，让它的出站写必然失败 */
    private static final class FailingOutbound extends ChannelOutboundHandlerAdapter {

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
            ReferenceCountUtil.release(msg);
            promise.setFailure(new IllegalStateException("模拟回写失败"));
        }
    }

}