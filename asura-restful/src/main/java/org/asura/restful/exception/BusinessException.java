package org.asura.restful.exception;

/**
 * 业务异常。{@code code} 与 HTTP 状态码一一对应，由
 * {@code GlobalExceptionHandler} 同时写进响应状态和响应体。
 *
 * <p>只保留四个真正被用到的工厂。原来还有 {@code unauthorized}，
 * 但这个模块没有鉴权，留着是死代码。
 */
public class BusinessException extends RuntimeException {

    private final int code;

    public BusinessException(int code, String message) {
        super(message);
        this.code = code;
    }

    public BusinessException(int code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public int getCode() {
        return code;
    }

    public static BusinessException badRequest(String message) {
        return new BusinessException(400, message);
    }

    public static BusinessException forbidden(String message) {
        return new BusinessException(403, message);
    }

    public static BusinessException notFound(String message) {
        return new BusinessException(404, message);
    }

    public static BusinessException internalError(String message) {
        return new BusinessException(500, message);
    }
}
