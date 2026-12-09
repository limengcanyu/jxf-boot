package org.asura.pulsar.support.exception;

/**
 * 事件不合法：结构错误、金额非法、状态跳转非法。
 *
 * <p>在消费端抛出时代表"这条消息重试多少次都没用"，因此一般会一路重试到上限后进死信，
 * 由人工或补偿程序处理。</p>
 */
public class OrderEventRejectedException extends RuntimeException {

    public OrderEventRejectedException(String message) {
        super(message);
    }

    public OrderEventRejectedException(String message, Throwable cause) {
        super(message, cause);
    }
}