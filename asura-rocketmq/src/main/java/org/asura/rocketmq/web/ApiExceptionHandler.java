package org.asura.rocketmq.web;

import org.asura.rocketmq.support.exception.ParcelNotFoundException;
import org.asura.rocketmq.support.exception.TracePublishException;
import org.asura.rocketmq.support.exception.TraceRejectedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 统一错误体，用 {@link ProblemDetail}（RFC 9457）。
 *
 * <p>状态码的划分是有意的：请求本身有问题（400/404）和中间件不可用（503）要分开，
 * 后者调用方应该重试，前者重试多少次都没用。</p>
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(TraceRejectedException.class)
    ProblemDetail onRejected(TraceRejectedException e) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
        detail.setTitle("轨迹不合法");
        return detail;
    }

    @ExceptionHandler(ParcelNotFoundException.class)
    ProblemDetail onNotFound(ParcelNotFoundException e) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
        detail.setTitle("运单不存在");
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

    /** 请求体不是合法 JSON，或 status 传了枚举里没有的值。 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail onUnreadable(HttpMessageNotReadableException e) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "请求体无法解析，请检查 JSON 结构与 status 取值");
        detail.setTitle("请求体不合法");
        return detail;
    }

    /**
     * broker 不可用返回 503 而不是 500：发送失败几乎总是临时性的，
     * 500 会让调用方以为是自己的请求有问题而放弃重试。
     */
    @ExceptionHandler(TracePublishException.class)
    ProblemDetail onPublishFailure(TracePublishException e) {
        log.error("发送轨迹失败", e);
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "消息中间件暂时不可用，请稍后重试");
        detail.setTitle("发送失败");
        return detail;
    }
}
