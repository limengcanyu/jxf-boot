package org.asura.arthas.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * tunnel 是否启用决定了 {@code /api/diagnostics/state} 会不会吐出外部地址。
 *
 * <p>判空和判空串缺一不可：配置文件里 {@code tunnel-server: ${ARTHAS_TUNNEL_SERVER:}}
 * 在没有环境变量时绑定出来的是**空串**，不是 null。只判 null 会导致"未配置"被当成"已启用"，
 * 接口里出现一个空的 tunnel 地址。
 */
class ArthasSettingsTest {

    @Test
    @DisplayName("null 与空串、纯空白都算未启用")
    void treatsBlankAsDisabled() {
        assertThat(new ArthasSettings("a", 3658, 8563, null).tunnelEnabled()).isFalse();
        assertThat(new ArthasSettings("a", 3658, 8563, "").tunnelEnabled()).isFalse();
        assertThat(new ArthasSettings("a", 3658, 8563, "   ").tunnelEnabled()).isFalse();
    }

    @Test
    @DisplayName("有地址才算启用")
    void treatsAddressAsEnabled() {
        ArthasSettings settings = new ArthasSettings("prod-1", 3658, 8563, "ws://tunnel.internal:7777/ws");

        assertThat(settings.tunnelEnabled()).isTrue();
        assertThat(settings.agentId()).isEqualTo("prod-1");
        assertThat(settings.telnetPort()).isEqualTo(3658);
        assertThat(settings.httpPort()).isEqualTo(8563);
    }
}