package org.asura.basic.dto;

/**
 * 统一响应体。
 *
 * <p>整改前三个演示各写各的：validation 的异常处理器直接 `return String`，
 * HTTP 状态码永远是 200，body 是纯文本；aop 的 controller 抛异常后回 Spring 默认的
 * {@code {"timestamp":...,"status":500,...}}。同一个模块里三种形状，调用方没法统一处理。
 *
 * @param code 业务码，与 HTTP 状态码保持一致
 * @param msg  给调用方看的说明
 * @param data 成功时的数据
 */
public record ApiResult<T>(int code, String msg, T data) {

    public static <T> ApiResult<T> ok(T data) {
        return new ApiResult<>(200, "操作成功", data);
    }

    public static <T> ApiResult<T> fail(int code, String msg) {
        return new ApiResult<>(code, msg, null);
    }
}