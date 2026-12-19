package org.asura.rabbitmq.web;

import lombok.extern.slf4j.Slf4j;
import org.asura.rabbitmq.exception.MessageNotRoutableException;
import org.asura.rabbitmq.exception.MessagePublishException;
import org.asura.rabbitmq.exception.OrderNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * 统一异常出口，返回 RFC 9457 {@code application/problem+json}。
 *
 * <p>框架侧的客户端错误（坏 JSON、缺必填参数、路径参数类型不对、方法不支持）必须各自映射成
 * 400/405：只有 {@code Exception} 兜底时它们会一起变成 500，调用方会以为服务端挂了而重试，
 * 而真正的问题在请求本身。</p>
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

    /**
     * 客户端把请求写错了：坏 JSON、缺必填参数、路径/查询参数类型不匹配。
     */
    @ExceptionHandler({HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class})
    public ProblemDetail handleBadRequest(Exception e) {
        log.debug("请求不合法: {}", e.getMessage());
        return problem(HttpStatus.BAD_REQUEST, "请求参数不合法", "请检查请求体 JSON 格式、必填参数与取值类型");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ProblemDetail handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        log.debug("请求方法不支持: {}", e.getMessage());
        return problem(HttpStatus.METHOD_NOT_ALLOWED, "请求方法不支持", e.getMessage());
    }

    private ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail == null ? title : detail);
        problem.setTitle(title);
        return problem;
    }
}
