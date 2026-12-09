package org.asura.pulsar;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Pulsar 示例：一个订单事件 topic，两个互不影响的订阅。
 *
 * <ul>
 *   <li>billing 订阅（Shared）：多实例分摊，命中幂等表后按序号单调推进，重复/迟到消息丢弃。</li>
 *   <li>audit 订阅（Exclusive）：单实例按顺序消费全量事件，用于审计流。</li>
 * </ul>
 *
 * <p>这正是 Pulsar 与 RabbitMQ 的核心差别：同一个 topic 上多个订阅各自维护游标，
 * 不需要为了"多方都收到"去建多个队列再绑定。</p>
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class AsuraPulsarApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraPulsarApplication.class, args);
    }

}