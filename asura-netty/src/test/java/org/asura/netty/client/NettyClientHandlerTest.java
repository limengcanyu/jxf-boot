package org.asura.netty.client;

import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 客户端回包回收：{@code AttributeKey} 上挂的 future 是"调用方拿得到服务端回了什么"的唯一通路。
 *
 * <p>三条分支对应三种真实故障：没人在等的回包（忽略）、连接被对端关掉（必须让等待者失败，
 * 不能挂到超时）、连接异常（失败 + 关连接）。原来这些分支全是一个 debug 日志，
 * 所以长连接断了以后 HTTP 接口照样返回"发送成功"。
 */
@DisplayName("NettyClientHandler：回包交给等待者")
class NettyClientHandlerTest {

    @Test
    @DisplayName("有等待者：收到回包就完成 future，并清掉挂载点")
    void completesPendingFuture() {
        EmbeddedChannel channel = new EmbeddedChannel(new NettyClientHandler());
        CompletableFuture<String> pending = new CompletableFuture<>();
        channel.attr(NettyClientHandler.PENDING_REPLY).set(pending);

        channel.writeInbound("{\"name\":\"张三\",\"address\":\"上海市宝山区\"}");

        assertThat(pending).isCompletedWithValue("{\"name\":\"张三\",\"address\":\"上海市宝山区\"}");
        assertThat(channel.attr(NettyClientHandler.PENDING_REPLY).get()).as("用完即清，避免下一条回包串到上一个请求")
                .isNull();
    }

    @Test
    @DisplayName("没有等待者的回包只是忽略，不抛异常")
    void ignoresReplyWithoutWaiter() {
        EmbeddedChannel channel = new EmbeddedChannel(new NettyClientHandler());

        channel.writeInbound("orphan reply");

        assertThat(channel.attr(NettyClientHandler.PENDING_REPLY).get()).isNull();
        assertThat(channel.isActive()).isTrue();
    }

    @Test
    @DisplayName("对端关连接时，还在等的请求必须失败，不能一直挂着")
    void failsPendingFutureOnChannelInactive() {
        EmbeddedChannel channel = new EmbeddedChannel(new NettyClientHandler());
        CompletableFuture<String> pending = new CompletableFuture<>();
        channel.attr(NettyClientHandler.PENDING_REPLY).set(pending);

        channel.finish();

        assertThatThrownBy(pending::join).hasCauseInstanceOf(IllegalStateException.class)
                .hasMessageContaining("服务端已关闭连接");
    }

    @Test
    @DisplayName("没有请求在等的时候关连接是正常行为，不产生异常")
    void channelInactiveWithoutWaiterIsSilent() {
        EmbeddedChannel channel = new EmbeddedChannel(new NettyClientHandler());

        channel.finish();

        assertThatCode(channel::checkException).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("连接异常：等待者拿到原始异常，连接被关闭")
    void failsPendingFutureAndClosesOnException() {
        EmbeddedChannel channel = new EmbeddedChannel(new NettyClientHandler());
        CompletableFuture<String> pending = new CompletableFuture<>();
        channel.attr(NettyClientHandler.PENDING_REPLY).set(pending);
        IllegalStateException cause = new IllegalStateException("连接被重置");

        channel.pipeline().fireExceptionCaught(cause);

        assertThatThrownBy(pending::join).hasCauseReference(cause);
        assertThat(channel.isOpen()).isFalse();
    }

    @Test
    @DisplayName("没有等待者时连接异常也不抛，只关连接")
    void exceptionWithoutWaiterClosesQuietly() {
        EmbeddedChannel channel = new EmbeddedChannel(new NettyClientHandler());

        channel.pipeline().fireExceptionCaught(new IllegalStateException("boom"));

        assertThat(channel.isOpen()).isFalse();
        assertThatCode(channel::checkException).doesNotThrowAnyException();
    }

}