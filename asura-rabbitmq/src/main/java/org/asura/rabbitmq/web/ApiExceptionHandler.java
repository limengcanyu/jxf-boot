package org.asura.rabbitmq.web;

import lombok.extern.slf4j.Slf4j;
import org.asura.rabbitmq.service.exception.MessageNotRoutableException;
import org.asura.rabbitmq.service.exception.MessagePublishException;
import org.asura.rabbitmq.service.exception.OrderNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 统一异常出口，返回 RFC 9457 {@code application/problem+json}。
 */
@Slf4j
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(OrderNotFoundException.class)
    public ProblemDetail handleNotFound(OrderNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "资源不存在", e.getMessage());
    }

    @ExceptionHandler({MessagePublishException.class, MessageNotRoutableException.class})
    public ProblemDetail handlePublishFailure(RuntimeException e) {
        // 消息没发出去意味着业务没有真正推进，返回 503 让调用方重试
        log.error("消息发送失败", e);
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "消息发送失败", e.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException e) {
        String detail = e.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .reduce((a, b) -> a + "; " + b)
                .orElse("参数不合法");
        return problem(HttpStatus.BAD_REQUEST, "参数校验失败", detail);
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception e) {
        log.error("未预期异常", e);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "服务内部错误", "请稍后重试或联系管理员");
    }

    private ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail == null ? title : detail);
        problem.setTitle(title);
        return problem;
    }
}
