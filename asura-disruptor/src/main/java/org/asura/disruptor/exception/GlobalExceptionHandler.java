package org.asura.disruptor.exception;

import org.asura.disruptor.dto.ErrorResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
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

    /**
     * 请求体缺失或不是合法 JSON。
     *
     * <p>不接的话状态码也是 400，但 body 换成 Spring 默认的 {@code {"timestamp","status","error","path"}}，
     * 调用方按 {@code {"error","message"}} 写的错误处理会拿不到 message，也分不清"少传了 body"
     * 和"JSON 语法错"。
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleUnreadableBody(HttpMessageNotReadableException e) {
        return ResponseEntity.badRequest()
                .body(new ErrorResponse("bad-request", "请求体缺失或不是合法的 JSON"));
    }
}