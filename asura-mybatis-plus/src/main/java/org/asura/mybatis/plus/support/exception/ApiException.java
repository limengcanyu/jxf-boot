package org.asura.mybatis.plus.support.exception;

/** 所有对外可见的业务异常的根，携带要回给调用方的 HTTP 语义。 */
public abstract class ApiException extends RuntimeException {

    protected ApiException(String message) {
        super(message);
    }

    protected ApiException(String message, Throwable cause) {
        super(message, cause);
    }
}
