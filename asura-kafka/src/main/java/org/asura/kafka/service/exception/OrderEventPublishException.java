package org.asura.kafka.service.exception;

/**
 * 消息没有成功写入 Kafka。
 *
 * <p>生产上这类异常必须往上抛：调用方要么回滚本地事务，要么写本地消息表等待重发。
 * 只打日志不抛，就是"用户下单成功、库存永远不知道"。</p>
 */
public class OrderEventPublishException extends RuntimeException {

    public OrderEventPublishException(String message) {
        super(message);
    }

    public OrderEventPublishException(String message, Throwable cause) {
        super(message, cause);
    }
}
