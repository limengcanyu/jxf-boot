package org.asura.rocketmq.support.exception;

/** 轨迹本身不满足业务规则（序号回退、终态之后又来新轨迹等）。 */
public class TraceRejectedException extends RuntimeException {

    public TraceRejectedException(String message) {
        super(message);
    }
}
