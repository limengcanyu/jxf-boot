package org.asura.async.exception;

/**
 * 核心下游（客户 / 库存）调用失败：依赖挂了，不是我们写错了。
 *
 * <p>单独成类型是为了让它落到 <b>502</b> 而不是 500。5xx 里 500 的含义是"服务端代码有缺陷"，
 * 值班的人会去翻堆栈、发告警；502 的含义是"上游依赖没给出有效响应"，该做的是看依赖的监控、
 * 决定是否降级。把依赖失败混进 500，等于每天制造一次假告警，真出代码缺陷时反而没人看。
 *
 * <p>与 {@link AggregationTimeoutException}（504，"等不及"）分开：一个是"对方明确错了"，
 * 一个是"对方太慢"。
 */
public class DownstreamFailureException extends RuntimeException {

    public DownstreamFailureException(String message, Throwable cause) {
        super(message, cause);
    }
}
