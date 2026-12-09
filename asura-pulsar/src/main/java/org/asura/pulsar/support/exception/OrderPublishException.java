package org.asura.pulsar.support.exception;

/**
 * 发送失败：broker 不可达、topic 无权限、消息超过大小上限等。
 *
 * <p>调用方必须知道"没发出去"，不能静默吞掉——消息丢了，后面的流程永远等不到它。</p>
 */
public class OrderPublishException extends RuntimeException {

    public OrderPublishException(String message, Throwable cause) {
        super(message, cause);
    }
}