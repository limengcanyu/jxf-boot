package org.asura.rabbitmq.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.annotation.Configuration;

/**
 * 给自动配置的 {@link RabbitTemplate} 挂上发送方确认与退回回调。
 *
 * <p>只做"注入既有模板并挂回调"，不自己 new：手工 new 会丢掉
 * {@code spring.rabbitmq.template.*} 里的重试、超时与 return 策略。</p>
 *
 * <p>回调里的日志是兜底观测；真正"发不出去就失败"靠 {@code ReliablePublisher} 等 confirm future，
 * 不要把可靠性寄托在日志上。</p>
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
public class RabbitTemplateConfig {

    public RabbitTemplateConfig(RabbitTemplate rabbitTemplate) {
        rabbitTemplate.setMandatory(true);
        rabbitTemplate.setConfirmCallback((correlation, ack, cause) -> {
            if (!ack) {
                log.warn("消息未被 broker 确认: id={}, cause={}", idOf(correlation), cause);
            }
        });
        rabbitTemplate.setReturnsCallback(returned -> log.warn(
                "消息无法路由: exchange={}, routingKey={}, replyCode={}, replyText={}",
                returned.getExchange(), returned.getRoutingKey(), returned.getReplyCode(), returned.getReplyText()));
    }

    private static String idOf(CorrelationData correlation) {
        return correlation == null ? "null" : correlation.getId();
    }
}
