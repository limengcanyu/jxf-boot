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

    /** 字段清空，允许在重试之间和 {@code @AfterEach} 里重复调用。 */
    @AfterEach
    void cleanup() {
        if (server != null) {
            server.close();
            server = null;
        }
        if (boss != null) {
            boss.shutdownGracefully();
            boss = null;
        }
        if (worker != null) {
            worker.shutdownGracefully();
            worker = null;
        }
    }

    @Test
    @DisplayName("按配置的端口监听，channel 处于 active 状态")
    void bindsConfiguredPort() throws Exception {
        // 与 AsuraNettyApplicationTest 同一套口径：freePort() 取到端口到真正 bind 之间有空窗，
        // 撞上"端口被抢"就换端口重来；真回归（端口没生效、channel 没起）是确定性的，
        // 重试五次仍红，不会被吞掉。
        int[] bound = new int[1];
        int port = withFreePort(attemptPort -> {
            server = new NettyServerBootstrap(serverBootstrap(), properties(attemptPort));
            server.run();
            assertThat(server.channel()).isNotNull();
            assertThat(server.channel().isActive()).isTrue();
            bound[0] = ((InetSocketAddress) server.channel().localAddress()).getPort();
        });

        assertThat(bound[0]).isEqualTo(port);
    }

    @Test
    @DisplayName("关闭后端口真的释放，不是挂在那里等对端关")
    void closeReleasesPort() throws Exception {
        withFreePort(attemptPort -> {
            server = new NettyServerBootstrap(serverBootstrap(), properties(attemptPort));
            server.run();

            server.close();

            assertThat(server.channel().isOpen()).isFalse();
            try (ServerSocket rebind = new ServerSocket(attemptPort)) {
                assertThat(rebind.getLocalPort()).isEqualTo(attemptPort);
            }
        });
    }

    @Test
    @DisplayName("没启动过就关闭不抛 NPE")
    void closeBeforeStartIsSafe() {
        server = new NettyServerBootstrap(serverBootstrap(), properties(freePort()));
        NettyServerBootstrap notStarted = new NettyServerBootstrap(serverBootstrap(), properties(freePort()));

        assertThatCode(notStarted::close).doesNotThrowAnyException();
    }

    /**
     * 拿一个空闲端口跑 {@code body}，只在"端口被别人抢走"时换端口重来（最多 5 次）。
     *
     * <p>{@code freePort()} 是先关掉探测用的 socket 再交给 Netty bind 的，两步之间那段空窗
     * 在 PIT 并行 / 本机有别的构建时会被踩到。真回归不会因为重试变绿：端口没生效、channel
     * 没起、close 没释放端口，这几次都同样失败，最后仍把异常抛出去。
     *
     * @return 实际用的端口
     */
    private int withFreePort(CheckedIntConsumer body) throws Exception {
        Exception last = null;
        for (int attempt = 1; attempt <= 5; attempt++) {
            cleanup();
            int port = freePort();
            try {
                body.accept(port);
                return port;
            } catch (Exception e) {
                if (!isPortConflict(e)) {
                    throw e;
                }
                last = e;
                Thread.sleep(50L * attempt);
            }
        }
        throw last;
    }

    /** 顺着 cause 链找 bind 冲突；Netty 抛 java.net.BindException，AssertJ/Netty 可能包几层。 */
    private static boolean isPortConflict(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof java.net.BindException) {
                return true;
            }
            if (String.valueOf(t.getMessage()).contains("Address already in use")) {
                return true;
            }
        }
        return false;
    }

    @FunctionalInterface
    private interface CheckedIntConsumer {
        void accept(int port) throws Exception;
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