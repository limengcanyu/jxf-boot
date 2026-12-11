package org.asura.disruptor.exception;

import org.asura.disruptor.dto.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 只处理两类"调用方能改的错"：环满（429）和参数缺失（400）。
 *
 * <p>不拦 {@code Exception}：演示模块里真正的服务端错误应该继续是 500，暴露出来，
 * 而不是被一个宽泛的 handler 变成好看的响应。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BufferFullException.class)
    public ResponseEntity<ErrorResponse> handleBufferFull(BufferFullException e) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body(new ErrorResponse("buffer-full", e.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> handleBadArgument(IllegalArgumentException e) {
        return ResponseEntity.badRequest()
                .body(new ErrorResponse("bad-request", e.getMessage()));
    }
}