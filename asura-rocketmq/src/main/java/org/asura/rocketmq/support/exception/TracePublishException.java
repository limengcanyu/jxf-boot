package org.asura.rocketmq.support.exception;

/** 发送轨迹到 broker 失败（不可达、超时、broker 拒绝）。 */
public class TracePublishException extends RuntimeException {

    public TracePublishException(String message) {
        super(message);
    }

    public TracePublishException(String message, Throwable cause) {
        super(message, cause);
    }
}
