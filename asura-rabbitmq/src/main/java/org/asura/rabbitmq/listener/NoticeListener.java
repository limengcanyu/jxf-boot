package org.asura.rabbitmq.listener;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import lombok.extern.slf4j.Slf4j;
import org.asura.rabbitmq.config.RabbitTopology;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * fanout 广播：同一条消息被多个队列各收一份（邮件、推送各干各的）。
 *
 * <p>用路由键区分不清楚的"通知"场景，fanout 比 topic 更直白：绑上就收，不用猜通配符。</p>
 */
@Slf4j
@Component
public class NoticeListener {

    /** 演示用：记录收到的通知，测试可断言两个监听器都收到了。 */
    private final List<String> received = new CopyOnWriteArrayList<>();

    @RabbitListener(queues = RabbitTopology.NOTICE_MAIL_QUEUE)
    public void onMailNotice(String notice) {
        log.info("邮件通知: {}", notice);
        received.add("mail:" + notice);
    }

    @RabbitListener(queues = RabbitTopology.NOTICE_PUSH_QUEUE)
    public void onPushNotice(String notice) {
        log.info("推送通知: {}", notice);
        received.add("push:" + notice);
    }

    public List<String> received() {
        return List.copyOf(received);
    }

    public void clear() {
        received.clear();
    }
}
