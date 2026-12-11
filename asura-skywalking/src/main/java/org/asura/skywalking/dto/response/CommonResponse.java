package org.asura.skywalking.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 统一响应体。
 *
 * <p>{@code code} 是业务码：成功固定 {@code 0}，失败等于 HTTP 状态码（400/404/500）。
 * **HTTP 状态码必须与错误类型一致**——整改前 {@code GlobalExceptionHandler} 对业务异常
 * 和校验失败都返回 {@code HttpStatus.OK}，于是"用户不存在"是 {@code HTTP 200 +
 * {"code":404}}，前端只判断 HTTP 状态就会把失败当成功。
 *
 * <p>原来 60 行 builder 改成 record，只留两个真正被调用的工厂。
 */
@Schema(description = "统一响应体")
public record CommonResponse<T>(
        @Schema(description = "业务码，成功为 0，失败等于 HTTP 状态码", example = "0") Integer code,
        @Schema(description = "说明", example = "success") String message,
        @Schema(description = "数据") T data) {

    public static <T> CommonResponse<T> success(T data) {
        return new CommonResponse<>(0, "success", data);
    }

    public static <T> CommonResponse<T> success() {
        return success(null);
    }

    public static <T> CommonResponse<T> error(Integer code, String message) {
        return new CommonResponse<>(code, message, null);
    }
}
