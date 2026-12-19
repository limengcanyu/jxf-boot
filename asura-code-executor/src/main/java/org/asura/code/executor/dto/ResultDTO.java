package org.asura.code.executor.dto;

import java.util.UUID;

/**
 * 统一响应体。
 *
 * <p>原来是 {@code @Data @Builder @NoArgsConstructor @AllArgsConstructor} 的可变 POJO，
 * 但没有任何调用方碰过 setter——所有实例都由 {@code success/fail} 工厂造出来。
 * 改 record 之后字段天然不可变，也省掉一整套 builder。
 *
 * @param code      业务码
 * @param msg       提示
 * @param data      数据
 * @param requestId 本次请求 ID，排查时用来把日志串起来
 * @param timestamp 毫秒时间戳
 */
public record ResultDTO<T>(int code, String msg, T data, String requestId, long timestamp) {

    public static <T> ResultDTO<T> success(T data) {
        return of(200, "操作成功", data);
    }

    public static <T> ResultDTO<T> fail(String msg) {
        return of(500, msg, null);
    }

    public static <T> ResultDTO<T> of(int code, String msg, T data) {
        return new ResultDTO<>(code, msg, data,
                UUID.randomUUID().toString().replace("-", ""),
                System.currentTimeMillis());
    }
}