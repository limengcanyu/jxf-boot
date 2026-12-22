package org.asura.async.exception;

/**
 * 聚合整体超时：下游在总闸时间内没全部回来。
 *
 * <p>单独成类型而不是抛 {@code IllegalStateException}，是为了让它能被映射成 504：
 * 这个错误的原因在"上游等不及"，不在"服务端写错了"。混进 500 里会被当成代码缺陷去查，
 * 而 5xx 里 500 和 504 的处置方式完全不同（前者发告警、后者看依赖）。
 */
public class AggregationTimeoutException extends RuntimeException {

    public AggregationTimeoutException(String message) {
        super(message);
    }
}