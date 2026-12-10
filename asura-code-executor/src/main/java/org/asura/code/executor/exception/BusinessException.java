package org.asura.code.executor.exception;

/**
 * 业务异常。
 *
 * <p>原来标了 {@code @Data}，等于给一个异常类生成全套 setter——异常一旦抛出就不该再改。
 * 现在只保留 {@code code} 的 getter。
 */
public class BusinessException extends RuntimeException {

    private final int code;

    public BusinessException(String message) {
        this(message, 500);
    }

    public BusinessException(String message, int code) {
        super(message);
        this.code = code;
    }

    public BusinessException(String message, Throwable cause) {
        super(message, cause);
        this.code = 500;
    }

    public int getCode() {
        return code;
    }
}