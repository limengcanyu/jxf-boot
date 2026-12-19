package org.asura.pulsar.listener;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.apache.pulsar.client.admin.PulsarAdmin;
import org.apache.pulsar.client.admin.PulsarAdminException;
import org.apache.pulsar.client.api.Message;
import org.apache.pulsar.client.api.PulsarClientException;
import org.asura.pulsar.domain.OrderEvent;
import org.asura.pulsar.domain.OrderEventType;
import org.asura.test.Wait;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 死信路径：消费端业务失败 → 原地重试 2 次 → 转入死信 topic。
 *
 * <p>只测成功路径等于没测消息可靠性：真正让人半夜爬起来的是"这条消息一直失败，
 * 现在它在哪、还能不能捞回来"。</p>
 *
 * <p>检查死信用 Admin API 而不是再起一个消费者——消费者订阅一个还不存在的 topic 时，
 * broker 会把该 topic 的 schema 登记成消费者声明的类型，之后投递端换个 schema 就会被拒。
 * Admin 查询是只读的，不会改变 topic 的状态。</p>
 */
class DeadLetterIT extends AbstractOrderEventIT {

    /** 死信检查用的临时订阅名，peek 不会推进位点。 */
    private static final String PEEK_SUBSCRIPTION = "it-dlq-peek";

    private PulsarAdmin admin;

    @BeforeEach
    void openAdmin() throws PulsarClientException {
        admin = PulsarAdmin.builder().serviceHttpUrl(httpServiceUrl()).build();
    }

    @AfterEach
    void closeAdmin() {
        admin.close();
    }

    @Test
    @DisplayName("非法状态跳转重试用尽后进入死信 topic")
    void shouldMoveToDeadLetterAfterRetries() throws PulsarAdminException {
        String orderId = "DLQ-" + UUID.randomUUID();

        // 直接发 SHIPPED：NEW 状态不接受，消费端必然失败
        publisher.publish(OrderEvent.of(orderId, 1, OrderEventType.SHIPPED, null));

        assertThat(awaitDeadLetters(orderId))
                .anySatisfy(message -> assertThat(new String(message.getValue(), StandardCharsets.UTF_8))
                        .contains(orderId));
    }

    @Test
    @DisplayName("失败的消息不留在记账视图里，避免半成品状态")
    void shouldNotLeavePartialState() throws PulsarAdminException {
        String orderId = "DLQ-" + UUID.randomUUID();

        publisher.publish(OrderEvent.of(orderId, 1, OrderEventType.SHIPPED, null));
        awaitDeadLetters(orderId);

        assertThat(billing.find(orderId)).isNull();
    }

    @Test
    @DisplayName("死信消息保留原 key，可以按订单号把它捞回来")
    void shouldKeepOriginalKeyOnDeadLetter() throws PulsarAdminException {
        String orderId = "DLQ-" + UUID.randomUUID();

        publisher.publish(OrderEvent.of(orderId, 1, OrderEventType.SHIPPED, null));

        assertThat(awaitDeadLetters(orderId))
                .anySatisfy(message -> assertThat(message.getKey()).isEqualTo(orderId));
    }

    /**
     * 轮询死信 topic 直到出现这条订单的消息，返回当前能 peek 到的全部死信。
     */
    private List<Message<byte[]>> awaitDeadLetters(String orderId) throws PulsarAdminException {
        Wait.until(() -> {
            try {
                return admin.topics().getStats(topics.deadLetterTopic()).getMsgInCounter() > 0
                        && peek().stream().anyMatch(message -> orderId.equals(message.getKey()));
            } catch (PulsarAdminException e) {
                // topic 还没被创建，继续等
                return false;
            }
        }, Duration.ofSeconds(30), "订单 " + orderId + " 的消息应最终进入死信 topic " + topics.deadLetterTopic());

        return peek();
    }

    private List<Message<byte[]>> peek() throws PulsarAdminException {
        return admin.topics().peekMessages(topics.deadLetterTopic(), PEEK_SUBSCRIPTION, 20);
    }
}