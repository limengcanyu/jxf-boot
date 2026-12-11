package org.asura.ai.alibaba.exception;

/**
 * 业务异常。
 *
 * <p>{@code code} 直接等于要返回的 HTTP 状态码，由 {@link GlobalExceptionHandler} 透传，
 * 不再出现"业务码写 404、HTTP 状态却是 200"这种双层协议。
 */
public class BusinessException extends RuntimeException {

    private final int code;

    public BusinessException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int getCode() {
        return code;
    }

    public static BusinessException badRequest(String message) {
        return new BusinessException(400, message);
    }

    public static BusinessException notFound(String message) {
        return new BusinessException(404, message);
    }

    /** 接口存在、能力尚未接入，用于图片生成与语音这类占位接口。 */
    public static BusinessException notImplemented(String message) {
        return new BusinessException(501, message);
    }

    /** 上游依赖（模型服务、Redis）不可用。 */
    public static BusinessException unavailable(String message) {
        return new BusinessException(503, message);
    }
}