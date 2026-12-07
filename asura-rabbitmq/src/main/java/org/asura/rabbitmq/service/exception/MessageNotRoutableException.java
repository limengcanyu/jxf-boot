package org.asura.rabbitmq.service.exception;

/**
 * 消息被 broker 退回：交换机存在但没有队列匹配该路由键。
 *
 * <p>这种情况 broker 仍会 ack（它确实收到了消息），只靠 publisher confirm 发现不了，
 * 必须同时开启 mandatory + returns 才能捕获。</p>
 */
public class MessageNotRoutableException extends RuntimeException {

    public MessageNotRoutableException(String exchange, String routingKey) {
        super("消息无法路由: exchange=" + exchange + ", routingKey=" + routingKey);
    }
}
