package org.asura.netty.server;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.logging.LogLevel;
import io.netty.handler.logging.LoggingHandler;
import io.netty.util.concurrent.DefaultThreadFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 服务端 Netty 组件。
 *
 * <p>原来有两个问题：
 * <ul>
 *   <li>三个 {@code EventLoopGroup} bean（{@code bossGroup} / {@code workerGroup} / 客户端的
 *       {@code group}）类型完全相同，靠字段名兜底匹配才能注入对，改名就串线；</li>
 *   <li>{@code serverBootstrap()} 里直接调 {@code bossGroup()} / {@code workerGroup()}，
 *       现在能拿到同一个 bean 只是因为 {@code @Configuration} 默认走 CGLIB 代理。</li>
 * </ul>
 * 现在改成方法参数注入 + {@code @Qualifier}，关系写在签名上。
 *
 * <p>线程池还给起了名字：原来日志里只有 {@code ntLoopGroup-4-2} 这种自动编号，
 * 看不出是 boss 还是 worker。
 */
@Configuration
public class NettyServerConfig {

    @Bean(destroyMethod = "shutdownGracefully")
    EventLoopGroup bossGroup() {
        return new NioEventLoopGroup(1, new DefaultThreadFactory("netty-boss"));
    }

    @Bean(destroyMethod = "shutdownGracefully")
    EventLoopGroup workerGroup() {
        return new NioEventLoopGroup(0, new DefaultThreadFactory("netty-worker"));
    }

    @Bean
    ServerBootstrap serverBootstrap(@Qualifier("bossGroup") EventLoopGroup bossGroup,
                                    @Qualifier("workerGroup") EventLoopGroup workerGroup) {
        return new ServerBootstrap()
                .group(bossGroup, workerGroup)
                .channel(NioServerSocketChannel.class)
                .handler(new LoggingHandler(LogLevel.INFO))
                .childHandler(new NettyServerInitializer());
    }
}