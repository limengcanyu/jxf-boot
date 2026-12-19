package org.asura.skywalking.exception;

/**
 * 业务异常。{@code code} 与 HTTP 状态码一一对应，由 {@code GlobalExceptionHandler}
 * 同时写进响应状态和响应体。
 *
 * <p>原来有两个问题：
 * <ul>
 *   <li>自己声明了 {@code private final String message} 字段，**遮蔽**了
 *       {@link Throwable#getMessage()}。Lombok 的 {@code @Getter} 生成同名方法，
 *       两个值分别来自构造参数和 {@code super(message)}，现在一致，但一旦有人只改其一
 *       就会出现"日志里的消息和接口返回的消息不一样"。</li>
 *   <li>还有一个 {@code BusinessException(String)} 默认 {@code code = -1}，
 *       而 {@code -1} 不是合法 HTTP 状态，落到处理器里只能当 500——"未分类异常"
 *       悄悄变成服务器错误。</li>
 * </ul>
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

    public static BusinessException notFound(String resourceName, Object id) {
        return new BusinessException(404, resourceName + "不存在，ID: " + id);
    }

    public static BusinessException duplicate(String fieldName, String value) {
        return new BusinessException(400, fieldName + "已存在: " + value);
    }

    public static BusinessException internalError(String message) {
        return new BusinessException(500, message);
    }
}
