package org.asura.jackson.entity;

/**
 * 泛型返回体：演示反序列化带泛型的结构必须用 TypeReference，
 * 直接传 ApiResult.class 会把 data 解析成 LinkedHashMap。
 */
public record ApiResult<T>(int code, String message, T data) {

    public static <T> ApiResult<T> ok(T data) {
        return new ApiResult<>(200, "OK", data);
    }
}
