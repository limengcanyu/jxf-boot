package org.asura.arthas.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.function.LongSupplier;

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
 *
 * <p>uptime 全部走注入时钟（毫秒 → 秒的除法在接缝后面），不再断言"JVM 已经跑满 1 秒"：
 * 上一版用 {@code isGreaterThan(0)} 钉这件事，机器快的时候整个测试类跑在前 1 秒内，
 * 真值本来就是 0，于是本地必红、CI 必绿——是断言错了，不是代码错了。
 */
class DiagnosticsControllerTest {

    private static final ArthasSettings DISABLED =
            new ArthasSettings("asura-arthas-demo", 3658, 8563, null);

    private static final ArthasSettings ENABLED =
            new ArthasSettings("prod-1", 3658, 8563, "ws://tunnel.internal:7777/ws");

    private static DiagnosticsController controller(ArthasSettings settings, DemoProperties demo,
            String applicationName, long uptimeMillis) {
        LongSupplier clock = () -> uptimeMillis;
        return new DiagnosticsController(settings, demo, applicationName, clock);
    }

    @Test
    @DisplayName("ping 永远 pong=true，并带上应用名")
    void answersPing() {
        DiagnosticsController controller = controller(DISABLED, new DemoProperties(0), "asura-arthas", 4_999);

        PingResponse response = controller.ping();

        assertThat(response.pong()).isTrue();
        assertThat(response.applicationName()).isEqualTo("asura-arthas");
        assertThat(response.uptimeSeconds()).isEqualTo(4);
    }

    @Test
    @DisplayName("ping 的 uptime 是秒不是毫秒：除以 1000 漏了会得到 1000 倍的数字")
    void reportsUptimeInSeconds() {
        assertThat(controller(DISABLED, new DemoProperties(0), "app", 0).ping().uptimeSeconds()).isZero();
        assertThat(controller(DISABLED, new DemoProperties(0), "app", 999).ping().uptimeSeconds()).isZero();
        assertThat(controller(DISABLED, new DemoProperties(0), "app", 1_000).ping().uptimeSeconds()).isEqualTo(1);
        assertThat(controller(DISABLED, new DemoProperties(0), "app", 1_500).ping().uptimeSeconds()).isEqualTo(1);
        assertThat(controller(DISABLED, new DemoProperties(0), "app", 86_400_000).ping().uptimeSeconds())
                .isEqualTo(86_400);
    }

    @Test
    @DisplayName("生产构造器拿的是真 JVM uptime：落在这轮读数的 ±1 秒内")
    void defaultConstructorUsesRealJvmUptime() {
        DiagnosticsController controller = new DiagnosticsController(DISABLED, new DemoProperties(0), "app");
        long before = java.lang.management.ManagementFactory.getRuntimeMXBean().getUptime() / 1000;
        long actual = controller.ping().uptimeSeconds();
        long after = java.lang.management.ManagementFactory.getRuntimeMXBean().getUptime() / 1000;

        assertThat(actual).isBetween(before, after);
    }

    @Test
    @DisplayName("未配 tunnel 时 tunnelServer 返回 null，tunnelEnabled=false")
    void hidesTunnelServerWhenDisabled() {
        DiagnosticsController controller = controller(DISABLED, new DemoProperties(0), "app", 2_000);

        DiagnosticsStateResponse state = controller.state();

        assertThat(state.tunnelEnabled()).isFalse();
        assertThat(state.tunnelServer()).isNull();
    }

    @Test
    @DisplayName("配了 tunnel 才回显地址")
    void exposesTunnelServerWhenEnabled() {
        DiagnosticsController controller = controller(ENABLED, new DemoProperties(0), "app", 2_000);

        DiagnosticsStateResponse state = controller.state();

        assertThat(state.tunnelEnabled()).isTrue();
        assertThat(state.tunnelServer()).isEqualTo("ws://tunnel.internal:7777/ws");
    }

    @Test
    @DisplayName("state 把三个端口、agentId 与演示延迟一起带出来，纯读配置")
    void reportsConfiguredSettings() {
        DiagnosticsController controller = controller(ENABLED, new DemoProperties(7), "app", 3_600_000);

        DiagnosticsStateResponse state = controller.state();

        assertThat(state.applicationName()).isEqualTo("app");
        assertThat(state.agentId()).isEqualTo("prod-1");
        assertThat(state.telnetPort()).isEqualTo(3658);
        assertThat(state.httpPort()).isEqualTo(8563);
        assertThat(state.latencyMillis()).isEqualTo(7L);
        assertThat(state.uptimeSeconds()).isEqualTo(3_600);
    }
}
