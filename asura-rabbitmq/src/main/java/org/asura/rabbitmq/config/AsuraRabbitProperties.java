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
}
