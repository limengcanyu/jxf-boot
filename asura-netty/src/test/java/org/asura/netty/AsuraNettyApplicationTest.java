package org.asura.netty;

import org.asura.netty.properties.NettyProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.net.ServerSocket;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 整个应用能不能起来：Spring 上下文 + Netty 服务端 + 客户端连自己。
 *
 * <p>端口全部取空闲端口：本机 8023 上很可能已经有实例在跑（开发者自己起的那份），
 * 用默认端口会 bind 失败——这是本模块最容易"本地绿、CI 红"的地方。
 */
@DisplayName("AsuraNettyApplication：完整启动")
class AsuraNettyApplicationTest {

    @Test
    @DisplayName("上下文能起来，服务端按配置的端口监听，客户端也连上了")
    void contextStarts() throws Exception {
        // freePort() 拿到的端口在真正 bind 之前有一段空窗，PIT 并行 8 个 minion 时
        // 别的进程可能正好抢走它——表现为"单独跑 surefire 全绿、PIT 却报
        // 1 tests did not pass without mutation"。撞上了就换个端口重来，不当作失败。
        Exception last = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                assertStartsOnFreePort();
                return;
            } catch (Exception e) {
                last = e;
            }
        }
        throw last;
    }

    private void assertStartsOnFreePort() throws Exception {
        int port = freePort();

        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(AsuraNettyApplication.class)
                .web(WebApplicationType.SERVLET)
                // 用命令行参数而不是 properties()：application.yml 里也有 netty 配置，
                // properties() 的优先级低于配置文件，会悄悄回落到 8023
                .run("--server.port=0", "--netty.server.port=" + port, "--netty.client.port=" + port)) {

            NettyProperties properties = context.getBean(NettyProperties.class);
            assertThat(properties.server().port()).isEqualTo(port);
            assertThat(properties.client().port()).isEqualTo(port);
            assertThat(context.getBean(org.asura.netty.client.NettyClientConnection.class)).isNotNull();
        }
    }

    private static int freePort() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

}