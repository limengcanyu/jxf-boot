package org.asura.i18n.utils;

/**
 * 统一返回结构。
 *
 * <p>原来是一个带 getter/setter 的可变类，但它从来没人 set 过——所有实例都由
 * {@code success} / {@code error} 两个静态工厂一次性建好。改成 record 之后
 * 天然不可变，也少了几十行样板。
 */
public record Result<T>(int code, String msg, T data) {

    public static <T> Result<T> success(T data) {
        return new Result<>(200, "success", data);
    }

    public static <T> Result<T> error(int code, String msg) {
        return new Result<>(code, msg, null);
    }

}