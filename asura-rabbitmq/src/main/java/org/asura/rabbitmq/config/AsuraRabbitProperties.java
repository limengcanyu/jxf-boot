package org.asura.rabbitmq.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * RabbitMQ 相关可调参数。
 *
 * @param publishTimeout 等待 broker 确认的超时时间，超时视为发送失败
 */
@ConfigurationProperties(prefix = "asura.rabbit")
public record AsuraRabbitProperties(@DefaultValue("3s") Duration publishTimeout) {

    /** 下界：只要大于 0 就有意义，0 与负数会让等待确认变成"立刻超时"。 */
    static final Duration MIN_PUBLISH_TIMEOUT = Duration.ofMillis(1);

    /**
     * 配置错要在启动时炸，而不是每条消息都 503。
     *
     * <p>实测 {@code --asura.rabbit.publish-timeout=0s} 时 broker 完全健康，但下单与广播全部返回
     * 503「等待 broker 确认超时」——{@code future.get(0, MILLISECONDS)} 在消息真正发出前就抛
     * {@link java.util.concurrent.TimeoutException}。这句提示会把排查引向 broker 网络与性能，
     * 而真实原因是一个配置项写成了 0。</p>
     */
    public AsuraRabbitProperties {
        if (publishTimeout == null || publishTimeout.compareTo(MIN_PUBLISH_TIMEOUT) < 0) {
            throw new IllegalArgumentException(
                    "asura.rabbit.publish-timeout 必须大于 0，当前: " + publishTimeout
                            + "；配成 0 或负数时每条消息都会在等待确认前立即超时，所有发送接口表现为 503");
        }
    }
}
