package org.asura.statemachine.web.exception;

import org.asura.statemachine.service.exception.IllegalTransitionException;
import org.asura.statemachine.service.exception.OrderException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 统一错误响应，格式为 RFC 9457 / RFC 7807 的 {@code application/problem+json}。
 * <p>
 * 注意这里<b>没有</b> {@code @ExceptionHandler(Exception.class)}：
 * 一把梭兜底会把 Spring 自己的 400/405/415（比如缺参数、方法不支持）全部变成 500，还掩盖真实缺陷。
 * 框架异常交给下面的 {@link ResponseEntityExceptionHandler} 与 Spring Boot 默认处理，
 * 只有业务异常才由这里翻译。
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(IllegalTransitionException.class)
    public ProblemDetail handleIllegalTransition(IllegalTransitionException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(ex.getStatus(), ex.getMessage());
        problem.setTitle("状态流转不被允许");
        problem.setProperty("currentStatus", ex.getCurrentStatus().name());
        problem.setProperty("rejectedEvent", ex.getEvent().name());
        problem.setProperty("allowedEvents", ex.getAllowedEvents().stream().map(Enum::name).toList());
        return problem;
    }

    @ExceptionHandler(OrderException.class)
    public ProblemDetail handleOrderException(OrderException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(ex.getStatus(), ex.getMessage());
        problem.setTitle("业务处理失败");
        return problem;
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
                                                                  HttpHeaders headers,
                                                                  HttpStatusCode status,
                                                                  WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "请求参数校验失败");
        problem.setTitle("参数校验失败");
        Map<String, String> errors = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(error -> errors.putIfAbsent(error.getField(), error.getDefaultMessage()));
        problem.setProperty("errors", errors);
        return ResponseEntity.status(status).headers(headers).body(problem);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
                                                                   HttpHeaders headers,
                                                                   HttpStatusCode status,
                                                                   WebRequest request) {
        // 请求体不是合法 JSON、或字段类型对不上：这是客户端问题，报 400，不要把堆栈刷进 error 日志
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "请求体无法解析，请检查 JSON 格式与字段类型");
        problem.setTitle("请求体格式错误");
        log.warn("请求体解析失败：{}", ex.getMostSpecificCause().getMessage());
        return ResponseEntity.status(status).headers(headers).body(problem);
    }
}