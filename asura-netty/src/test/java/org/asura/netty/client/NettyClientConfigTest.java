package org.asura.netty.client;

import io.netty.bootstrap.Bootstrap;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.socket.nio.NioSocketChannel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 客户端 bean 的接线：group 是这个 Configuration 建的，Bootstrap 必须真正用上它。
 *
 * <p>原来三个 group（服务端 boss/worker + 客户端 group）类型完全一样，靠字段名兜底注入；
 * 一旦哪天 bootstrap 里自己 `new NioEventLoopGroup()`，漏掉的是线程池复用，
 * 表现只是"线程数变多了、关服务时有泄漏"，不看这里根本发现不了。
 */
@DisplayName("NettyClientConfig：客户端 Netty 组件")
class NettyClientConfigTest {

    private final NettyClientConfig config = new NettyClientConfig();

    private EventLoopGroup group;

    @AfterEach
    void shutdown() {
        if (group != null) {
            group.shutdownGracefully();
        }
    }

    @Test
    @DisplayName("Bootstrap 用的是同一个 clientGroup，channel 类型是 NioSocketChannel")
    void bootstrapUsesClientGroup() {
        group = config.clientGroup();
        Bootstrap bootstrap = config.bootstrap(group);

        assertThat(bootstrap.config().group()).isSameAs(group);
        assertThat(bootstrap.config().channelFactory().newChannel()).isInstanceOf(NioSocketChannel.class);
        assertThat(bootstrap.config().handler()).isInstanceOf(NettyClientInitializer.class);
    }

}