package org.asura.netty.client;

import io.netty.bootstrap.Bootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.util.Attribute;
import org.asura.netty.exception.NettyTransportException;
import org.asura.netty.properties.NettyProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import org.mockito.Answers;

import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 连接管理最容易"假成功"的地方：发出去没人看结果。这里把三条语义钉死——
 * <b>发送 = 发出去并拿到回包</b>、<b>长连接断了重连一次</b>、<b>临时连接用完就关（失败也要关）</b>。
 *
 * <p>通道用 mock：回包通过"设置 future 时立即完成"来模拟，不必真的开端口。
 */
@DisplayName("NettyClientConnection：长连接 / 临时连接 / 重连")
class NettyClientConnectionTest {

    private static final String HOST = "127.0.0.1";

    private static final int PORT = 8023;

    private final Bootstrap bootstrap = mock(Bootstrap.class);

    private final NettyProperties properties = new NettyProperties(
            new NettyProperties.Server(PORT), new NettyProperties.Client(HOST, PORT));

    private final NettyClientConnection connection = new NettyClientConnection(bootstrap, properties);

    @Test
    @DisplayName("临时连接：发完拿到回包，并且关掉连接")
    void sendTemporaryClosesConnection() throws Exception {
        Channel channel = replying("{\"name\":\"张三\"}");
        when(bootstrap.connect(HOST, PORT)).thenReturn(connected(channel));

        assertThat(connection.sendTemporary("{}")).isEqualTo("{\"name\":\"张三\"}");

        verify(channel).close();
    }

    @Test
    @DisplayName("临时连接：发送失败也必须关连接，不能漏连接")
    void sendTemporaryClosesOnFailure() throws Exception {
        Channel channel = failing(new IllegalStateException("对端已关闭"));
        when(bootstrap.connect(HOST, PORT)).thenReturn(connected(channel));

        assertThatThrownBy(() -> connection.sendTemporary("{}")).isInstanceOf(ExecutionException.class);

        verify(channel).close();
    }

    @Test
    @DisplayName("长连接：第二次发送复用同一条连接，不再新建")
    void persistentReusesChannel() throws Exception {
        Channel channel = replying("OK");
        when(bootstrap.connect(HOST, PORT)).thenReturn(connected(channel));

        assertThat(connection.sendPersistent("{}")).isEqualTo("OK");
        assertThat(connection.sendPersistent("{}")).isEqualTo("OK");

        verify(bootstrap, times(1)).connect(anyString(), anyInt());
    }

    @Test
    @DisplayName("长连接：这次失败就重连一次再发，不把失败藏成成功")
    void persistentReconnectsOnceOnFailure() throws Exception {
        Channel broken = failing(new IllegalStateException("服务端已关闭连接，未收到回包"));
        Channel healthy = replying("OK");
        when(bootstrap.connect(HOST, PORT)).thenReturn(connected(broken), connected(healthy));

        assertThat(connection.sendPersistent("{}")).isEqualTo("OK");

        verify(broken).close();
        verify(bootstrap, times(2)).connect(anyString(), anyInt());
    }

    @Test
    @DisplayName("长连接：连接还在但已经断了，下一次发送跳过它直接重连")
    void persistentSkipsDeadChannel() throws Exception {
        // 建连时不判 active，所以这里第一次被问到就是"第二次发送"，直接给 false
        Channel dead = replying("OK");
        when(dead.isActive()).thenReturn(false);
        Channel healthy = replying("OK");
        when(bootstrap.connect(HOST, PORT)).thenReturn(connected(dead), connected(healthy));

        assertThat(connection.sendPersistent("{}")).isEqualTo("OK");
        assertThat(connection.sendPersistent("{}")).isEqualTo("OK");

        // 复用前先判 active：死连接不能再往里写，否则只能等到超时
        verify(bootstrap, times(2)).connect(anyString(), anyInt());
    }

    @Test
    @DisplayName("连不上时也重试一次，重试成功才算发送成功")
    void persistentRetriesAfterConnectFailure() throws Exception {
        Channel healthy = replying("OK");
        when(bootstrap.connect(HOST, PORT)).thenThrow(new RuntimeException("Connection refused"))
                .thenReturn(connected(healthy));

        assertThat(connection.sendPersistent("{}")).isEqualTo("OK");

        verify(bootstrap, times(2)).connect(anyString(), anyInt());
    }

    @Test
    @DisplayName("启动时连不上只记 warn，不让整个应用起不来")
    void runToleratesConnectFailure() throws Exception {
        when(bootstrap.connect(HOST, PORT)).thenThrow(new RuntimeException("Connection refused"));

        assertThatCode(() -> connection.run()).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("启动时连得上就建好长连接，后续发送直接复用")
    void runEstablishesChannel() throws Exception {
        Channel channel = replying("OK");
        when(bootstrap.connect(HOST, PORT)).thenReturn(connected(channel));

        connection.run();
        assertThat(connection.sendPersistent("{}")).isEqualTo("OK");

        verify(bootstrap, times(1)).connect(anyString(), anyInt());
    }

    /** 回包立即完成，模拟服务端已经应答 */
    @SuppressWarnings("unchecked")
    private static Channel replying(String reply) throws InterruptedException {
        Channel channel = mock(Channel.class);
        Attribute<CompletableFuture<String>> pending = mock(Attribute.class);
        when(channel.attr(NettyClientHandler.PENDING_REPLY)).thenReturn(pending);
        doAnswer(invocation -> {
            invocation.<CompletableFuture<String>>getArgument(0).complete(reply);
            return null;
        }).when(pending).set(any());
        return wired(channel);
    }

    /** 等待中的回包以异常结束，模拟"写下去了但连接已断" */
    @SuppressWarnings("unchecked")
    private static Channel failing(Throwable cause) throws InterruptedException {
        Channel channel = mock(Channel.class);
        Attribute<CompletableFuture<String>> pending = mock(Attribute.class);
        when(channel.attr(NettyClientHandler.PENDING_REPLY)).thenReturn(pending);
        doAnswer(invocation -> {
            invocation.<CompletableFuture<String>>getArgument(0).completeExceptionally(cause);
            return null;
        }).when(pending).set(any());
        return wired(channel);
    }

    private static Channel wired(Channel channel) throws InterruptedException {
        ChannelFuture writeFuture = mock(ChannelFuture.class);
        when(writeFuture.sync()).thenReturn(writeFuture);
        when(channel.writeAndFlush(any())).thenReturn(writeFuture);
        when(channel.isActive()).thenReturn(true);
        ChannelFuture closeFuture = mock(ChannelFuture.class);
        when(closeFuture.awaitUninterruptibly(1, TimeUnit.SECONDS)).thenReturn(true);
        when(channel.close()).thenReturn(closeFuture);
        return channel;
    }

    /**
     * 用 Answer 而不是 {@code when(...)}：这个 helper 是写在 {@code thenReturn(...)} 里的，
     * 里面再开一层 stubbing 会撞上 {@code UnfinishedStubbingException}。
     */
    private static ChannelFuture connected(Channel channel) {
        return mock(ChannelFuture.class, invocation -> switch (invocation.getMethod().getName()) {
            case "sync" -> invocation.getMock();
            case "channel" -> channel;
            default -> Answers.RETURNS_DEFAULTS.answer(invocation);
        });
    }


    @Test
    @DisplayName("连接被拒：Netty 用 sneaky throw 抛受检 IOException，必须包成 NettyTransportException")
    void connectRefusedBecomesTransportException() {
        // Netty 的 Promise.sync() 失败时走 PlatformDependent.throwException(cause)，
        // 抛出来的是 java.net.ConnectException —— 静态类型上是受检异常。
        // 只 catch RuntimeException 的话它会一路冒到兜底 500，接口看起来像"服务崩了"。
        when(bootstrap.connect(HOST, PORT)).thenAnswer(invocation -> {
            throw new java.net.ConnectException("Connection refused");
        });

        assertThatThrownBy(() -> connection.sendTemporary("{}"))
                .isInstanceOf(NettyTransportException.class)
                .hasMessageContaining("连接 " + HOST + ":" + PORT)
                .hasRootCauseInstanceOf(java.net.ConnectException.class);
    }

    @Test
    @DisplayName("写出失败：也包成 NettyTransportException，别落进兜底 500")
    @SuppressWarnings("unchecked")
    void writeFailureBecomesTransportException() throws Exception {
        Channel channel = mock(Channel.class);
        Attribute<CompletableFuture<String>> pending = mock(Attribute.class);
        when(channel.attr(NettyClientHandler.PENDING_REPLY)).thenReturn(pending);
        wired(channel);
        // 覆盖 wired 里那个"写成功"的默认桩：写出这一步就失败
        ChannelFuture write = mock(ChannelFuture.class);
        when(write.sync()).thenThrow(new IllegalStateException("缓冲区已关闭"));
        when(channel.writeAndFlush(any())).thenReturn(write);
        when(bootstrap.connect(HOST, PORT)).thenReturn(connected(channel));

        assertThatThrownBy(() -> connection.sendTemporary("{}"))
                .isInstanceOf(NettyTransportException.class)
                .hasMessageContaining("消息写出失败");
    }

    @Test
    @DisplayName("等连接时被打断：InterruptedException 原样上抛，不能被包成传输异常")
    void interruptedWhileConnectingPropagates() throws Exception {
        ChannelFuture pending = mock(ChannelFuture.class);
        when(pending.sync()).thenThrow(new InterruptedException("interrupted"));
        when(bootstrap.connect(HOST, PORT)).thenReturn(pending);

        assertThatThrownBy(() -> connection.sendTemporary("{}")).isInstanceOf(InterruptedException.class);
    }

    @Test
    @DisplayName("等写出时被打断：同样原样上抛")
    @SuppressWarnings("unchecked")
    void interruptedWhileWritingPropagates() throws Exception {
        Channel channel = mock(Channel.class);
        Attribute<CompletableFuture<String>> pending = mock(Attribute.class);
        when(channel.attr(NettyClientHandler.PENDING_REPLY)).thenReturn(pending);
        wired(channel);
        ChannelFuture write = mock(ChannelFuture.class);
        when(write.sync()).thenThrow(new InterruptedException("interrupted"));
        when(channel.writeAndFlush(any())).thenReturn(write);
        when(bootstrap.connect(HOST, PORT)).thenReturn(connected(channel));

        assertThatThrownBy(() -> connection.sendTemporary("{}")).isInstanceOf(InterruptedException.class);
    }
}