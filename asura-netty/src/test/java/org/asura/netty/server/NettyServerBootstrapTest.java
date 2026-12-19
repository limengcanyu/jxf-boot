package org.asura.netty.server;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import org.asura.netty.properties.NettyProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.ServerSocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * 服务端启停：端口必须来自 {@code netty.server.port}（原来写死 8023，改 yml 毫无反应），
 * 关的时候必须真的 close，而不是 {@code closeFuture().sync()} 等别人来关。
 *
 * <p>这里开的是真实的 localhost 端口（不是容器），端口先取一个空闲的再 bind，避免和本机 8023 撞车。
 */
@DisplayName("NettyServerBootstrap：启动 / 关闭")
class NettyServerBootstrapTest {

    private EventLoopGroup boss;

    private EventLoopGroup worker;

    private NettyServerBootstrap server;

    @AfterEach
    void cleanup() {
        if (server != null) {
            server.close();
        }
        if (boss != null) {
            boss.shutdownGracefully();
        }
        if (worker != null) {
            worker.shutdownGracefully();
        }
    }

    @Test
    @DisplayName("按配置的端口监听，channel 处于 active 状态")
    void bindsConfiguredPort() throws Exception {
        int port = freePort();
        server = new NettyServerBootstrap(serverBootstrap(), properties(port));

        server.run();

        assertThat(server.channel()).isNotNull();
        assertThat(server.channel().isActive()).isTrue();
        assertThat(((InetSocketAddress) server.channel().localAddress()).getPort()).isEqualTo(port);
    }

    @Test
    @DisplayName("关闭后端口真的释放，不是挂在那里等对端关")
    void closeReleasesPort() throws Exception {
        int port = freePort();
        server = new NettyServerBootstrap(serverBootstrap(), properties(port));
        server.run();

        server.close();

        assertThat(server.channel().isOpen()).isFalse();
        try (ServerSocket rebind = new ServerSocket(port)) {
            assertThat(rebind.getLocalPort()).isEqualTo(port);
        }
    }

    @Test
    @DisplayName("没启动过就关闭不抛 NPE")
    void closeBeforeStartIsSafe() {
        server = new NettyServerBootstrap(serverBootstrap(), properties(freePort()));
        NettyServerBootstrap notStarted = new NettyServerBootstrap(serverBootstrap(), properties(freePort()));

        assertThatCode(notStarted::close).doesNotThrowAnyException();
    }

    private ServerBootstrap serverBootstrap() {
        boss = new NioEventLoopGroup(1);
        worker = new NioEventLoopGroup(1);
        return new ServerBootstrap()
                .group(boss, worker)
                .channel(NioServerSocketChannel.class)
                .childHandler(new NettyServerInitializer());
    }

    private static NettyProperties properties(int port) {
        return new NettyProperties(new NettyProperties.Server(port), new NettyProperties.Client("127.0.0.1", port));
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (Exception e) {
            throw new IllegalStateException("取不到空闲端口", e);
        }
    }

}