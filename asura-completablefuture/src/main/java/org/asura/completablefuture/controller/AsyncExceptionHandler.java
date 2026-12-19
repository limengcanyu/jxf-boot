package org.asura.completablefuture.controller;

import org.asura.completablefuture.dto.AsyncErrorResponse;
import org.asura.completablefuture.exception.AsyncTaskException;
import org.asura.completablefuture.exception.AsyncTimeoutException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 把编排层的两类异常翻成网关语义的状态码。
 *
 * <p>聚合接口自己不产生业务错误，它的失败都是"下游不配合"：
 * 超时是 504，下游报错是 502。让它们冒成 500 会把责任误算到本服务头上，
 * 调用方也没法按状态码决定是重试还是降级。
 */
@RestControllerAdvice
public class AsyncExceptionHandler {

    @ExceptionHandler(AsyncTimeoutException.class)
    public ResponseEntity<AsyncErrorResponse> onTimeout(AsyncTimeoutException error) {
        return ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT)
                .body(new AsyncErrorResponse("ASYNC_TIMEOUT", error.getMessage()));
    }

    @ExceptionHandler(AsyncTaskException.class)
    public ResponseEntity<AsyncErrorResponse> onTaskFailure(AsyncTaskException error) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(new AsyncErrorResponse("ASYNC_TASK_FAILED", error.getMessage()));
    }
}
