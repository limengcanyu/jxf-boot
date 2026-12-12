package org.asura.rocketmq.exception;

/** 轨迹无法序列化成消息体。 */
public class TraceEncodeException extends RuntimeException {

    public TraceEncodeException(String message, Throwable cause) {
        super(message, cause);
    }
}
