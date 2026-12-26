package org.asura.netty;

import org.asura.netty.properties.NettyProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 配置对象。
 *
 * <p>原来 {@code NettyProperties} 只有 host/port 两个字段，服务端压根没读——
 * 端口写死在 {@code NettyServerBootstrap.PORT}。这里除了测默认值，
 * 更重要的是钉住"服务端与客户端是两个独立配置"这件事。
 */
class NettyPropertiesTest {

    @Test
    @DisplayName("什么都不配时，服务端 8023、客户端连本机 8023")
    void defaults() {
        NettyProperties properties = new NettyProperties(null, null);

        assertThat(properties.server().port()).isEqualTo(8023);
        assertThat(properties.client().host()).isEqualTo("127.0.0.1");
        assertThat(properties.client().port()).isEqualTo(8023);
    }

    @Test
    @DisplayName("只配服务端端口时，客户端端口跟着走")
    void clientPortFollowsServerPort() {
        NettyProperties properties = new NettyProperties(new NettyProperties.Server(9100), null);

        assertThat(properties.client().port()).isEqualTo(9100);
    }

    @Test
    @DisplayName("服务端和客户端端口可以不一样：服务端听 9100，客户端连 8023")
    void serverAndClientPortAreIndependent() {
        NettyProperties properties = new NettyProperties(
                new NettyProperties.Server(9100),
                new NettyProperties.Client("192.168.1.10", 8023));

        assertThat(properties.server().port()).isEqualTo(9100);
        assertThat(properties.client().host()).isEqualTo("192.168.1.10");
        assertThat(properties.client().port()).isEqualTo(8023);
    }

    @Test
    @DisplayName("端口越界直接失败，不要等到 bind 时才报一个看不懂的错")
    void invalidPortFailsFast() {
        assertThatThrownBy(() -> new NettyProperties.Server(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("netty.server.port");
        assertThatThrownBy(() -> new NettyProperties.Server(70000))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NettyProperties.Client("127.0.0.1", -1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("netty.client.port");
    }

    @Test
    @DisplayName("1 和 65535 是两个合法端点，多一个少一个都不行")
    void portBoundariesAreInclusive() {
        // 边界写成 < 1 / <= 1 或 > 65535 / >= 65535 时，只有把两个端点都钉住才判得出来
        assertThat(new NettyProperties.Server(1).port()).isEqualTo(1);
        assertThat(new NettyProperties.Server(65535).port()).isEqualTo(65535);
        assertThat(new NettyProperties.Client("127.0.0.1", 65535).port()).isEqualTo(65535);

        assertThatThrownBy(() -> new NettyProperties.Server(65536))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("65536");
        assertThatThrownBy(() -> new NettyProperties.Client("127.0.0.1", 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("netty.client.port");
    }

    @Test
    @DisplayName("主机名空白时回退到 127.0.0.1")
    void blankHostFallsBack() {
        NettyProperties properties = new NettyProperties(
                new NettyProperties.Server(8023),
                new NettyProperties.Client("   ", 8023));

        assertThat(properties.client().host()).isEqualTo("127.0.0.1");
    }

    @Test
    @DisplayName("主机名给 null 时同样回退，不能把 null 传给 Bootstrap")
    void nullHostFallsBack() {
        NettyProperties properties = new NettyProperties(
                new NettyProperties.Server(8023),
                new NettyProperties.Client(null, 8023));

        assertThat(properties.client().host()).isEqualTo("127.0.0.1");
    }
}