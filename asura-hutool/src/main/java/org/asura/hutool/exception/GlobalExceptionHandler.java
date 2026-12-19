package org.asura.hutool.exception;

import org.asura.hutool.dto.ApiErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 把"调用方传错了"统一收敛成 400。
 *
 * <p>Hutool 的 {@code DateException}、{@code CryptoException} 都是 {@code RuntimeException} 的子类，
 * 不是 {@code IllegalArgumentException}，不在这里转换的话它们会一路冒到容器变成 500，
 * 让调用方以为服务出故障了。
 *
 * <p>只拦 {@link IllegalArgumentException}，不拦 {@code Exception}：真正的问题该继续是 500。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiErrorResponse> handleBadRequest(IllegalArgumentException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiErrorResponse("bad-request", e.getMessage()));
    }

    /**
     * 少传必填参数（{@code GET /api/hutool/mask} 不带 mobile）时，Spring 抛的是
     * {@link MissingServletRequestParameterException}，不是 {@code IllegalArgumentException}。
     * 不接的话状态码虽然是 400，body 却换成 Spring 默认的 {@code {"timestamp","status","error","path"}}，
     * 调用方拿到的和别的错误不是一个结构，也看不出少的是哪个参数。
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiErrorResponse> handleMissingParameter(MissingServletRequestParameterException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiErrorResponse("bad-request", "缺少必填参数: " + e.getParameterName()));
    }
}
