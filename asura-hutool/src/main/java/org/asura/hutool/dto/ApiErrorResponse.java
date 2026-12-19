package org.asura.hutool.dto;

/** 错误响应体：哪类错误 + 给人看的原因，不透出异常栈 */
public record ApiErrorResponse(String error, String message) {
}
