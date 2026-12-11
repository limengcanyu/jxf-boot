package org.asura.knife4j.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 统一响应信封。
 *
 * <p>原来并存两个字段完全相同的类：{@code Rest<T>} 和 {@code RestMessage}（后者 data 是 {@code Object}），
 * 外加一套没有出处的 {@code errCode=8200} 编码。合并成一个泛型信封，成功/失败各一个工厂方法。
 *
 * <p>用 class 而不是 record：{@code @Schema} 要挂在 setter/字段上，
 * 而且 OpenAPI 组件模型对 bean 的生成结果更稳定。
 *
 * @param <T> 业务数据类型
 */
@Schema(description = "统一响应")
public class ApiResult<T> {

    @Schema(description = "是否成功", example = "true")
    private boolean success = true;

    @Schema(description = "业务码，0 表示成功", example = "0")
    private int code;

    @Schema(description = "提示信息", example = "操作成功")
    private String message;

    @Schema(description = "业务数据")
    private T data;

    public static <T> ApiResult<T> ok(T data) {
        ApiResult<T> result = new ApiResult<>();
        result.code = 0;
        result.message = "操作成功";
        result.data = data;
        return result;
    }

    public static <T> ApiResult<T> fail(int code, String message) {
        ApiResult<T> result = new ApiResult<>();
        result.success = false;
        result.code = code;
        result.message = message;
        return result;
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public int getCode() {
        return code;
    }

    public void setCode(int code) {
        this.code = code;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public T getData() {
        return data;
    }

    public void setData(T data) {
        this.data = data;
    }
}