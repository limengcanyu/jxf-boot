package org.asura.rabbitmq.listener;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.asura.rabbitmq.config.RabbitTopology;
import org.asura.rabbitmq.service.ReliablePublisher;
import org.asura.test.Wait;
import org.asura.test.container.AbstractRabbitIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * fanout 广播：一条消息被两个队列各消费一次。
 */
@SpringBootTest
class FanoutIT extends AbstractRabbitIntegrationTest {

    @Autowired
    private ReliablePublisher publisher;

    @Autowired
    private NoticeListener noticeListener;

    @Autowired
    private AmqpAdmin amqpAdmin;

    @BeforeEach
    void cleanUp() {
        noticeListener.clear();
        amqpAdmin.purgeQueue(RabbitTopology.NOTICE_MAIL_QUEUE, true);
        amqpAdmin.purgeQueue(RabbitTopology.NOTICE_PUSH_QUEUE, true);
    }

    @Test
    @DisplayName("广播消息被邮件与推送两个监听器各收到一次")
    void shouldFanoutToBothQueues() {
        String notice = "系统维护通知-" + System.nanoTime();

        publisher.publish(RabbitTopology.NOTICE_EXCHANGE, "", notice);

        Wait.until(() -> noticeListener.received().size() >= 2, Duration.ofSeconds(10), "广播消息未被两个队列都消费");
        assertThat(noticeListener.received())
                .contains("mail:" + notice, "push:" + notice);
    }
}
