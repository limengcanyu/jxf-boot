package org.asura.rocketmq.support.exception;

/** 消息体无法解析成轨迹，属于毒消息，重试也不会成功。 */
public class TraceDecodeException extends RuntimeException {

    public TraceDecodeException(String message, Throwable cause) {
        super(message, cause);
    }
}
