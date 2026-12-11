package org.asura.jackson.dto;

/** 错误响应体：哪类错误 + 给人看的原因 */
public record ApiErrorResponse(String error, String message) {
}
