package org.asura.rocketmq.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * RocketMQ 连接与消费参数。
 *
 * <p>namesrv 地址带默认值是为了本机能直接 {@code java -jar} 跑起来；
 * 换环境时用环境变量覆盖，不要把地址写进 jar。</p>
 *
 * @param namesrvAddr       NameServer 地址，多个用分号分隔
 * @param producerGroup     生产者组，事务消息回查才用得上，普通消息仅用于标识来源
 * @param traceTopic        轨迹 topic，三个 tag 共用
 * @param traceConsumerGroup 轨迹消费者组（顺序消费）
 * @param alertConsumerGroup 告警消费者组（并发消费）
 * @param sendTimeoutMillis 单条发送超时，broker 不可达时决定接口多久返回 503
 * @param reminderDelayLevel 超时提醒使用的 RocketMQ 延迟级别（3 表示 10 秒）
 */
@ConfigurationProperties("asura.rocketmq")
public record RocketMqProperties(
        @DefaultValue("127.0.0.1:9876") String namesrvAddr,
        @DefaultValue("asura-parcel-producer") String producerGroup,
        @DefaultValue("asura-parcel-trace") String traceTopic,
        @DefaultValue("asura-parcel-trace-consumer") String traceConsumerGroup,
        @DefaultValue("asura-parcel-alert-consumer") String alertConsumerGroup,
        @DefaultValue("3000") int sendTimeoutMillis,
        @DefaultValue("3") int reminderDelayLevel) {

    public RocketMqProperties {
        requireText(namesrvAddr, "asura.rocketmq.namesrv-addr");
        requireText(producerGroup, "asura.rocketmq.producer-group");
        requireText(traceTopic, "asura.rocketmq.trace-topic");
        requireText(traceConsumerGroup, "asura.rocketmq.trace-consumer-group");
        requireText(alertConsumerGroup, "asura.rocketmq.alert-consumer-group");
        if (sendTimeoutMillis <= 0) {
            throw new IllegalArgumentException("asura.rocketmq.send-timeout-millis 必须为正数，实际 " + sendTimeoutMillis);
        }
        // 延迟级别只有 1~18，超出会被 broker 直接拒绝；在启动期拦住比运行期才发现要好
        if (reminderDelayLevel < 1 || reminderDelayLevel > 18) {
            throw new IllegalArgumentException("asura.rocketmq.reminder-delay-level 必须在 1~18 之间，实际 " + reminderDelayLevel);
        }
    }

    private static void requireText(String value, String property) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(property + " 不能为空");
        }
    }
}
