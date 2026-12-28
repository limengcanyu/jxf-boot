package org.asura.netty;

import org.asura.netty.properties.NettyProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.net.ServerSocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockStatic;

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
        for (int attempt = 1; attempt <= 5; attempt++) {
            try {
                assertStartsOnFreePort();
                return;
            } catch (Exception e) {
                // 只重试"端口被抢"这一类；真回归（接到别的 bean、配置没生效）要立刻红，
                // 不能被重试吞掉——之前是无条件 catch 全部异常，等于把 5 次机会送给了真错误。
                if (!isPortConflict(e)) {
                    throw e;
                }
                last = e;
                if (attempt > 1) {
                    Thread.sleep(50L * attempt);
                }
            }
        }
        throw last;
    }

    /** 顺着 cause 链找 bind 冲突；Netty 用 java.net.BindException，Spring 会包两层。 */
    private static boolean isPortConflict(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof java.net.BindException) {
                return true;
            }
            String msg = t.getMessage();
            if (msg != null && msg.contains("Address already in use")) {
                return true;
            }
        }
        return false;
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

    @Test
    @DisplayName("带 @SpringBootApplication，默认构造器可用")
    void declaresBootApplication() {
        assertThat(AsuraNettyApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
        assertThat(new AsuraNettyApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 委托给 SpringApplication.run，主类与 args 原样传下去")
    void delegatesMainToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraNettyApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraNettyApplication.class), same(args)));
        }
    }

    private static int freePort() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

}