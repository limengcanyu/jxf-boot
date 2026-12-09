package org.asura.pulsar.listener;

import org.asura.pulsar.config.PulsarTopics;
import org.asura.pulsar.service.AuditTrail;
import org.asura.pulsar.service.BillingProjection;
import org.asura.pulsar.service.OrderEventPublisher;
import org.asura.test.container.AbstractPulsarIntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * 订单事件流集成测试基类。
 *
 * <p>所有 *IT 共用同一个 Spring 上下文和同一个 Pulsar 容器，但每个测试用自己的订单号，
 * 因此不需要跨测试清理 broker 里的历史消息，也不会因为执行顺序不同而互相影响。</p>
 *
 * <p>topic 名带随机后缀：本地反复跑测试时不会读到上一次运行留下的位点和残留消息。</p>
 */
@SpringBootTest
public abstract class AbstractOrderEventIT extends AbstractPulsarIntegrationTest {

    private static final String SUFFIX = Long.toString(System.nanoTime(), 36);

    @Autowired
    protected OrderEventPublisher publisher;

    @Autowired
    protected BillingProjection billing;

    @Autowired
    protected AuditTrail audit;

    @Autowired
    protected PulsarTopics topics;

    @DynamicPropertySource
    static void orderTopics(DynamicPropertyRegistry registry) {
        registry.add("asura.pulsar.order-topic",
                () -> "persistent://public/default/asura-orders-it-" + SUFFIX);
        registry.add("asura.pulsar.dead-letter-topic",
                () -> "persistent://public/default/asura-orders-it-" + SUFFIX + "-dlq");
    }
}