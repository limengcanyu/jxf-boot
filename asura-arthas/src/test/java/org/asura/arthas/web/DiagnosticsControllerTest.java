package org.asura.arthas.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.asura.arthas.config.ArthasSettings;
import org.asura.arthas.config.DemoProperties;
import org.asura.arthas.web.dto.DiagnosticsStateResponse;
import org.asura.arthas.web.dto.PingResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 诊断自检接口。
 *
 * <p>{@code state} 里有一处"故意不返回"的逻辑：tunnel 未启用时 {@code tunnelServer} 必须是
 * {@code null} 而不是空串。空串会被前端当成"配置了但连不上"，null 才是"没配"。
 */
class DiagnosticsControllerTest {

    private static final ArthasSettings DISABLED =
            new ArthasSettings("asura-arthas-demo", 3658, 8563, null);

    private static final ArthasSettings ENABLED =
            new ArthasSettings("prod-1", 3658, 8563, "ws://tunnel.internal:7777/ws");

    @Test
    @DisplayName("ping 永远 pong=true，并带上应用名")
    void answersPing() {
        DiagnosticsController controller = new DiagnosticsController(DISABLED, new DemoProperties(0), "asura-arthas");

        PingResponse response = controller.ping();

        assertThat(response.pong()).isTrue();
        assertThat(response.applicationName()).isEqualTo("asura-arthas");
        assertThat(response.uptimeSeconds()).isGreaterThan(0);
    }

    @Test
    @DisplayName("ping 的 uptime 是秒不是毫秒：除以 1000 漏了会得到一个永远很大的数字")
    void reportsUptimeInSeconds() {
        DiagnosticsController controller = new DiagnosticsController(DISABLED, new DemoProperties(0), "app");

        long uptimeSeconds = controller.ping().uptimeSeconds();
        long jvmMillis = java.lang.management.ManagementFactory.getRuntimeMXBean().getUptime();

        assertThat(uptimeSeconds).isLessThanOrEqualTo(jvmMillis / 1000 + 1);
    }

    @Test
    @DisplayName("未配 tunnel 时 tunnelServer 返回 null，tunnelEnabled=false")
    void hidesTunnelServerWhenDisabled() {
        DiagnosticsController controller = new DiagnosticsController(DISABLED, new DemoProperties(0), "app");

        DiagnosticsStateResponse state = controller.state();

        assertThat(state.tunnelEnabled()).isFalse();
        assertThat(state.tunnelServer()).isNull();
    }

    @Test
    @DisplayName("配了 tunnel 才回显地址")
    void exposesTunnelServerWhenEnabled() {
        DiagnosticsController controller = new DiagnosticsController(ENABLED, new DemoProperties(0), "app");

        DiagnosticsStateResponse state = controller.state();

        assertThat(state.tunnelEnabled()).isTrue();
        assertThat(state.tunnelServer()).isEqualTo("ws://tunnel.internal:7777/ws");
    }

    @Test
    @DisplayName("state 把三个端口、agentId 与演示延迟一起带出来，纯读配置")
    void reportsConfiguredSettings() {
        DiagnosticsController controller = new DiagnosticsController(ENABLED, new DemoProperties(7), "app");

        DiagnosticsStateResponse state = controller.state();

        assertThat(state.applicationName()).isEqualTo("app");
        assertThat(state.agentId()).isEqualTo("prod-1");
        assertThat(state.telnetPort()).isEqualTo(3658);
        assertThat(state.httpPort()).isEqualTo(8563);
        assertThat(state.latencyMillis()).isEqualTo(7L);
        assertThat(state.uptimeSeconds())
                .as("JVM 跑到这里早已超过 1 秒，返回 0 说明算的是个常量")
                .isGreaterThan(0);
    }
}