package org.asura.camunda.common.exception;

import org.asura.camunda.common.ErrorCode;

/**
 * 业务异常。只用于可预期、需要返回给调用方的场景；
 * 系统级异常交给全局处理器兜底，避免把内部细节暴露出去。
 */
public class BizException extends RuntimeException {

    private final ErrorCode errorCode;

    public BizException(ErrorCode errorCode) {
        super(errorCode.message());
        this.errorCode = errorCode;
    }

    public BizException(ErrorCode errorCode, String detail) {
        super(errorCode.message() + "：" + detail);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
