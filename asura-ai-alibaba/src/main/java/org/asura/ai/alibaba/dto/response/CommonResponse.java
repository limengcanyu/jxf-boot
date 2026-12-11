package org.asura.ai.alibaba.dto.response;

/**
 * 统一错误体。
 *
 * @param code    HTTP 状态码同值
 * @param message 可直接展示给调用方的说明
 */
public record CommonResponse(int code, String message) {

    public static CommonResponse of(int code, String message) {
        return new CommonResponse(code, message);
    }
}
