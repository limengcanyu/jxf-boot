package org.asura.restful.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 统一响应体。
 *
 * <p>改成 record 后 builder 整块删掉：原来 130 行里 90 行是 builder 的样板，
 * 真正有信息量的只有 4 个字段和几个静态工厂。残留的
 * {@code badRequest/unauthorized/forbidden/notFound/internalError} 五个工厂没人调用
 * （异常走 {@code BusinessException} 统一出口），一并删除。
 *
 * @param code      业务码，与 HTTP 状态码保持一致
 * @param message   说明
 * @param data      数据
 * @param timestamp 服务端时间戳（毫秒）
 */
@Schema(description = "API响应")
public record ApiResponse<T>(
        @Schema(description = "响应码", example = "200") Integer code,
        @Schema(description = "响应消息", example = "success") String message,
        @Schema(description = "响应数据") T data,
        @Schema(description = "时间戳") Long timestamp) {

    public static <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>(200, "success", data, System.currentTimeMillis());
    }

    public static <T> ApiResponse<T> created(T data) {
        return new ApiResponse<>(201, "created", data, System.currentTimeMillis());
    }

    public static <T> ApiResponse<T> error(Integer code, String message) {
        return new ApiResponse<>(code, message, null, System.currentTimeMillis());
    }

    public static <T> ApiResponse<T> error(Integer code, String message, T data) {
        return new ApiResponse<>(code, message, data, System.currentTimeMillis());
    }
}
