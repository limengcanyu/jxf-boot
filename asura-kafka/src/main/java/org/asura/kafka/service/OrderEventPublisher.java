package org.asura.kafka.service;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.asura.kafka.config.AsuraKafkaProperties;
import org.asura.kafka.config.KafkaTopic;
import org.asura.kafka.domain.OrderEvent;
import org.asura.kafka.exception.OrderEventPublishException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Service;

/**
 * 发消息并等结果，失败抛异常。
 *
 * <p>{@code KafkaTemplate#send} 是异步的，返回的 future 不取结果就等于不问结果：
 * broker 挂了、topic 不存在、消息太大，全都悄无声息。这里同步等一小会儿，
 * 超过 {@code asura.kafka.send-timeout} 视为失败——超时后消息仍可能写成功（只是确认慢），
 * 所以消费端仍必须幂等，不能靠"发送失败"来保证不重复。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderEventPublisher {

    private final KafkaTemplate<String, OrderEvent> kafkaTemplate;
    private final AsuraKafkaProperties properties;

    public void publish(OrderEvent event) {
        // key 用 orderId：同一订单永远进同一分区，事件顺序才有意义
        try {
            SendResult<String, OrderEvent> result = kafkaTemplate
                    .send(KafkaTopic.ORDER_EVENTS, event.orderId(), event)
                    .get(properties.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
            log.debug("订单事件已写入: orderId={}, partition={}, offset={}",
                    event.orderId(),
                    result.getRecordMetadata().partition(),
                    result.getRecordMetadata().offset());
        } catch (TimeoutException e) {
            throw new OrderEventPublishException("等待 Kafka 确认超时: orderId=" + event.orderId(), e);
        } catch (ExecutionException e) {
            throw new OrderEventPublishException("写入 Kafka 失败: orderId=" + event.orderId(), e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new OrderEventPublishException("等待 Kafka 确认被中断: orderId=" + event.orderId(), e);
        } catch (org.springframework.kafka.KafkaException | org.apache.kafka.common.KafkaException e) {
            // broker 不可达时 send() 会先阻塞到 max.block.ms 再同步抛异常（不是返回失败的 future）。
            // 这一段以前漏了：线上表现为请求挂满一分钟、回 500，调用方以为是自己参数写错了。
            Throwable cause = e.getCause() == null ? e : e.getCause();
            throw new OrderEventPublishException("写入 Kafka 失败: orderId=" + event.orderId(), cause);
        }
    }
}
