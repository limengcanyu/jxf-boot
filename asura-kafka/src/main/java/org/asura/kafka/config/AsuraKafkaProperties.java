package org.asura.kafka.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 可调参数。
 *
 * @param sendTimeout 等待 broker 确认的时长，超时按发送失败处理
 */
@ConfigurationProperties(prefix = "asura.kafka")
public record AsuraKafkaProperties(@DefaultValue("5s") Duration sendTimeout) {
}
