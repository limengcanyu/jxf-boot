package org.asura.netty.server;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.logging.LoggingHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 服务端 bean 的接线：boss/worker 分开、boss 只留 1 个线程（多留纯属浪费），
 * 且 ServerBootstrap 必须真正用这两个 group，不能再自己 new。
 */
@DisplayName("NettyServerConfig：boss / worker 分工")
class NettyServerConfigTest {

    private final NettyServerConfig config = new NettyServerConfig();

    private EventLoopGroup boss;

    private EventLoopGroup worker;

    @AfterEach
    void shutdown() {
        if (boss != null) {
            boss.shutdownGracefully();
        }
        if (worker != null) {
            worker.shutdownGracefully();
        }
    }

    @Test
    @DisplayName("boss 只开 1 个线程，worker 按 CPU 核数（0 表示默认）")
    void bossHasSingleThread() {
        boss = config.bossGroup();
        worker = config.workerGroup();

        assertThat(boss).hasSize(1);
        assertThat(worker).hasSizeGreaterThanOrEqualTo(1);
    }

    @Test
    @DisplayName("ServerBootstrap 用同一个 boss/worker，channel 是 NioServerSocketChannel，子链交给 initializer")
    void serverBootstrapWiring() {
        boss = config.bossGroup();
        worker = config.workerGroup();

        ServerBootstrap bootstrap = config.serverBootstrap(boss, worker);

        assertThat(bootstrap.config().group()).isSameAs(boss);
        assertThat(bootstrap.config().childGroup()).isSameAs(worker);
        assertThat(bootstrap.config().channelFactory().newChannel()).isInstanceOf(NioServerSocketChannel.class);
        assertThat(bootstrap.config().handler()).isInstanceOf(LoggingHandler.class);
        assertThat(bootstrap.config().childHandler()).isInstanceOf(NettyServerInitializer.class);
    }

}