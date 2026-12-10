package org.asura.netty.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * netty 相关配置。
 *
 * <p>原来是扁平的 {@code netty.host} / {@code netty.port}，把"服务端监听在哪"和"客户端连哪"
 * 混在同一个 key 上，配不出"服务端听 8023、客户端连 192.168.1.10"这种最常见的场景。
 * 更糟的是服务端压根没读配置：端口写死在 {@code NettyServerBootstrap.PORT}，
 * 改 yml 完全不生效。现在拆成 {@code netty.server.*} 与 {@code netty.client.*}。
 */
@ConfigurationProperties("netty")
public record NettyProperties(Server server, Client client) {

    public NettyProperties {
        if (server == null) {
            server = new Server(8023);
        }
        if (client == null) {
            // 客户端默认连本机服务端，保持"同一个应用里自连自"的示例行为
            client = new Client("127.0.0.1", server.port());
        }
    }

    public record Server(@DefaultValue("8023") int port) {
        public Server {
            requirePort(port, "netty.server.port");
        }
    }

    public record Client(@DefaultValue("127.0.0.1") String host, @DefaultValue("8023") int port) {
        public Client {
            if (host == null || host.isBlank()) {
                host = "127.0.0.1";
            }
            requirePort(port, "netty.client.port");
        }
    }

    private static void requirePort(int port, String key) {
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException(key + " 必须是 1~65535 之间的端口，当前：" + port);
        }
    }
}