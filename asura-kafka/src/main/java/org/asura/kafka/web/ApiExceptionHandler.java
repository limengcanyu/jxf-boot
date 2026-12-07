package org.asura.kafka.web;

import lombok.extern.slf4j.Slf4j;
import org.asura.kafka.service.exception.OrderEventPublishException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 统一异常输出，格式遵循 RFC 9457（{@link ProblemDetail}）。
 */
@Slf4j
@RestControllerAdvice
public class ApiExceptionHandler {

    /** 消息没写进去：对调用方是"暂时不可用"，可以重试。 */
    @ExceptionHandler(OrderEventPublishException.class)
    public ProblemDetail handlePublishFailure(OrderEventPublishException e) {
        log.error("订单事件投递失败", e);
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "消息投递失败", e.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException e) {
        String detail = e.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + " " + error.getDefaultMessage())
                .findFirst()
                .orElse("参数不合法");
        return problem(HttpStatus.BAD_REQUEST, "参数校验失败", detail);
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception e) {
        log.error("未预期的异常", e);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "服务内部错误", null);
    }

    private ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail == null ? title : detail);
        problem.setTitle(title);
        return problem;
    }
}
