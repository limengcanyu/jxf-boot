package org.asura.jackson.dto;

/**
 * 泛型返回体。
 *
 * <p>演示两件事：反序列化带泛型的结构必须用 {@code TypeReference}，直接传 {@code ApiResult.class}
 * 会把 {@code data} 解析成 {@code LinkedHashMap}；序列化时是 Java 层调用，不存在这个问题。
 */
public record ApiResult<T>(int code, String message, T data) {

    public static <T> ApiResult<T> ok(T data) {
        return new ApiResult<>(200, "OK", data);
    }
}
