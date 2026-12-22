package org.asura.caffeine.dto;

import org.springframework.http.HttpStatus;

/**
 * 统一错误体：{@code error} 是稳定的机器码（前端按它分支），{@code status} 是 HTTP 状态码，
 * {@code details} 是给人看的说明，可能为 null。
 *
 * <p>整改前只有缓存名写错这一条出口带结构化错误体（{@code {error, cache}}），
 * 其余 400/404/405 走的是 Boot 默认的 {@code {timestamp, status, error, path}}——
 * 同一个接口的失败响应有两种形状，前端要写两套解析。现在全部收敛成这一种。
 */
public record ApiErrorResponse(String error, int status, String details) {

    public static ApiErrorResponse of(String error, HttpStatus status, String details) {
        return new ApiErrorResponse(error, status.value(), details);
    }
}