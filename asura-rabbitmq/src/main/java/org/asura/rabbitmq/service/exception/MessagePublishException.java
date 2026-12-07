package org.asura.rabbitmq.service.exception;

/**
 * 消息发送失败：broker 未确认、超时或通道异常。
 */
public class MessagePublishException extends RuntimeException {

    public MessagePublishException(String message, Throwable cause) {
        super(message, cause);
    }

    public MessagePublishException(String message) {
        super(message);
    }
}
