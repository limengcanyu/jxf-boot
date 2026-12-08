package org.asura.liteflow.service.exception;

import org.springframework.http.HttpStatus;

/**
 * 链路执行失败但不是业务异常：说明某个组件自己崩了（NPE、序列化、下游超时未包装）。
 * 这类错误要暴露成 500 并带着日志去查，不要伪装成 400。
 */
public class FlowExecutionException extends OrderFlowException {

    public FlowExecutionException(String chainId, Throwable cause) {
        super(HttpStatus.INTERNAL_SERVER_ERROR, "流程执行失败：" + chainId);
        initCause(cause);
    }
}