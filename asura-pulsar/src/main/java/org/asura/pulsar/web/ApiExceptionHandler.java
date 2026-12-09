package org.asura.pulsar.web;

import org.asura.pulsar.support.exception.OrderEventRejectedException;
import org.asura.pulsar.support.exception.OrderNotFoundException;
import org.asura.pulsar.support.exception.OrderPublishException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 统一错误体。用 {@link ProblemDetail}（RFC 9457）而不是自定义结构：
 * 客户端和网关已经认识 {@code status}/{@code title}/{@code detail} 这套字段。
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(OrderEventRejectedException.class)
    ProblemDetail onRejected(OrderEventRejectedException e) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
        detail.setTitle("订单事件不合法");
        return detail;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail onInvalidRequest(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + " " + error.getDefaultMessage())
                .reduce((left, right) -> left + "; " + right)
                .orElse("请求参数不合法");
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, message);
        detail.setTitle("请求参数不合法");
        return detail;
    }

    @ExceptionHandler(OrderNotFoundException.class)
    ProblemDetail onNotFound(OrderNotFoundException e) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
        detail.setTitle("订单不存在");
        return detail;
    }

    /**
     * broker 不可用返回 503 而不是 500：这是临时性故障，客户端应当重试，
     * 500 会让调用方以为是自己的请求有问题。
     */
    @ExceptionHandler(OrderPublishException.class)
    ProblemDetail onPublishFailure(OrderPublishException e) {
        log.error("发布订单事件失败", e);
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "消息中间件暂时不可用，请稍后重试");
        detail.setTitle("发送失败");
        return detail;
    }
}