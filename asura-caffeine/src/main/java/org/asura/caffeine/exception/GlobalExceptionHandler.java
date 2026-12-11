package org.asura.caffeine.exception;

import org.asura.caffeine.dto.CacheErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 只处理"调用方用错了缓存名"这一种情况。
 *
 * <p>不拦 {@code Exception}：演示模块里 500 应该继续是 500，让问题暴露出来，
 * 而不是被一个宽泛的 handler 变成一个好看但没信息量的响应。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(CacheNotConfiguredException.class)
    public ResponseEntity<CacheErrorResponse> handleNotConfigured(CacheNotConfiguredException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new CacheErrorResponse("cache-not-configured", e.getCacheName()));
    }
}