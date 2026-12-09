package org.asura.arthas.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Arthas agent 的对外开口，只读一份绑定给 {@code /api/diagnostics/state} 展示用。
 *
 * <p>为什么不直接注入 starter 的 {@code ArthasProperties}：那是个可变 POJO，且 spring-boot-configuration-processor
 * 在它的元数据里没有默认值，读出来全是 null。自己声明一个 record，取值口径明确，测试里排除 arthas 自动配置也不会缺 bean。
 *
 * <p>三个端口全部走环境变量覆盖：{@code ARTHAS_AGENT_ID} / {@code ARTHAS_TELNET_PORT} /
 * {@code ARTHAS_HTTP_PORT} / {@code ARTHAS_TUNNEL_SERVER}。默认不连 tunnel server —— 诊断通道不该默认指向任何外部地址。
 */
@ConfigurationProperties("arthas")
public record ArthasSettings(

        @DefaultValue("asura-arthas-demo") String agentId,

        @DefaultValue("3658") int telnetPort,

        @DefaultValue("8563") int httpPort,

        String tunnelServer) {

    /** tunnel server 为空表示只在本机 attach，不对外注册。 */
    public boolean tunnelEnabled() {
        return tunnelServer != null && !tunnelServer.isBlank();
    }
}
