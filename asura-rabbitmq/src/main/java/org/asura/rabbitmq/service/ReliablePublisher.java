package org.asura.rabbitmq.service;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.asura.rabbitmq.config.AsuraRabbitProperties;
import org.asura.rabbitmq.service.exception.MessageNotRoutableException;
import org.asura.rabbitmq.service.exception.MessagePublishException;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;

/**
 * 可靠发送：等到 broker 确认才算成功，路由不到就抛异常。
 *
 * <p>三个必须同时具备的条件：</p>
 * <ol>
 *   <li>每条消息带唯一 messageId，便于幂等消费和排查；</li>
 *   <li>投递模式设为 PERSISTENT，配合 durable 队列才能在 broker 重启后存活；</li>
 *   <li>同步等待 confirm，并用 correlation 上的 returned 判断是否被退回。</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReliablePublisher {

    private final RabbitTemplate rabbitTemplate;
    private final AsuraRabbitProperties properties;

    /**
     * 发送并等待确认，失败抛异常由调用方决定重试或回滚业务。
     *
     * @return 本次消息的 messageId
     */
    public String publish(String exchange, String routingKey, Object payload) {
        String messageId = UUID.randomUUID().toString();
        CorrelationData correlation = new CorrelationData(messageId);

        try {
            rabbitTemplate.convertAndSend(exchange, routingKey, payload, message -> {
                message.getMessageProperties().setMessageId(messageId);
                message.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                return message;
            }, correlation);
        } catch (AmqpException e) {
            throw new MessagePublishException("消息发送异常: exchange=" + exchange + ", routingKey=" + routingKey, e);
        }

        CorrelationData.Confirm confirm = awaitConfirm(correlation, exchange, routingKey);
        if (!confirm.isAck()) {
            throw new MessagePublishException("broker 拒绝接收消息: " + confirm.getReason());
        }
        if (correlation.getReturned() != null) {
            throw new MessageNotRoutableException(exchange, routingKey);
        }
        log.debug("消息已确认: id={}, exchange={}, routingKey={}", messageId, exchange, routingKey);
        return messageId;
    }

    private CorrelationData.Confirm awaitConfirm(CorrelationData correlation, String exchange, String routingKey) {
        CompletableFuture<CorrelationData.Confirm> future = correlation.getFuture();
        try {
            return future.get(properties.publishTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new MessagePublishException("等待 broker 确认超时: exchange=" + exchange + ", routingKey=" + routingKey, e);
        } catch (ExecutionException e) {
            throw new MessagePublishException("等待 broker 确认失败: " + e.getCause(), e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MessagePublishException("等待 broker 确认被中断", e);
        }
    }
}
