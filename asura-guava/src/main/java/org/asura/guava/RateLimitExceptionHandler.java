package org.asura.guava;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * 限流拒绝统一转成 429 + Retry-After，调用方可以据此退避重试。
 *
 * 不再直接往 HttpServletResponse 里写字符串：那样状态码和响应体格式都脱离全局约定，
 * 前端也无法区分"限流"与"服务异常"。
 */
@RestControllerAdvice
public class RateLimitExceptionHandler {

    @ExceptionHandler(RateLimitExceededException.class)
    public ResponseEntity<Map<String, Object>> handle(RateLimitExceededException ex) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, Long.toString(ex.getRetryAfterSeconds()))
                .body(Map.of("code", HttpStatus.TOO_MANY_REQUESTS.value(), "message", ex.getMessage()));
    }
}
