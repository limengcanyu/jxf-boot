package org.asura.netty.server;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import lombok.extern.slf4j.Slf4j;
import org.asura.netty.properties.NettyProperties;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;

/**
 * 启动 Netty 服务端。
 *
 * <p>端口来自 {@code netty.server.port}。原来写死 {@code static final int PORT = 8023}，
 * 而 {@code NettyProperties} 里那个 {@code netty.port} 只有客户端在读——改 yml 服务端毫无反应。
 */
@Slf4j
@Order(1)
@Component
public class NettyServerBootstrap implements CommandLineRunner {

    private final ServerBootstrap serverBootstrap;
    private final NettyProperties properties;

    private volatile Channel channel;

    public NettyServerBootstrap(ServerBootstrap serverBootstrap, NettyProperties properties) {
        this.serverBootstrap = serverBootstrap;
        this.properties = properties;
    }

    @Override
    public void run(String... args) throws Exception {
        int port = properties.server().port();
        channel = serverBootstrap.bind(port).sync().channel();
        log.info("服务端已监听 {}（boss={}，worker 线程数由 CPU 核数决定）", channel.localAddress(), "netty-boss");
    }

    /** 供测试断言端口与是否在监听。 */
    public Channel channel() {
        return channel;
    }

    @PreDestroy
    public void close() {
        if (channel != null) {
            channel.close().syncUninterruptibly();
        }
        log.info("服务端已关闭");
    }
}