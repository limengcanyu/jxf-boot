package org.asura.netty.client;

import io.netty.bootstrap.Bootstrap;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.util.concurrent.DefaultThreadFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 客户端 Netty 组件。
 *
 * <p>bean 名从 {@code group} 改成 {@code clientGroup}：原来服务端 {@code bossGroup} /
 * {@code workerGroup} 和客户端 {@code group} 三个 bean 类型一样，靠字段名兜底才能注入对。
 */
@Configuration
public class NettyClientConfig {

    @Bean(destroyMethod = "shutdownGracefully")
    EventLoopGroup clientGroup() {
        return new NioEventLoopGroup(0, new DefaultThreadFactory("netty-client"));
    }

    @Bean
    Bootstrap bootstrap(@Qualifier("clientGroup") EventLoopGroup clientGroup) {
        return new Bootstrap()
                .group(clientGroup)
                .channel(NioSocketChannel.class)
                .handler(new NettyClientInitializer());
    }
}