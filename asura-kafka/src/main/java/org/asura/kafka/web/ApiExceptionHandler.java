package org.asura.kafka.web;

import java.util.LinkedHashMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.asura.kafka.exception.OrderEventPublishException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 统一异常输出，格式遵循 RFC 9457（{@link ProblemDetail}）。
 *
 * <p>出口按"调用方该怎么办"分六类：503 表示消息没进 Kafka、可以重试；400 表示请求本身有问题
 * （字段校验失败 / 请求体读不出来），改请求再发；404、405 表示路径或方法写错；只有 500 才是服务自己出错。</p>
 *
 * <p>两条踩过的坑：①不能只有一个 {@code @ExceptionHandler(Exception.class)} 兜底，那会把空 body、坏 JSON、
 * 字段类型不对、路径写错统统抬成 500，调用方会拿"改参数就能成功"的请求去做无谓重试，日志里也全是 ERROR；
 * ②{@code @RestControllerAdvice} 不写 {@code @Order} 时优先级最低，Boot 自带的
 * {@code ProblemDetailsExceptionHandler} 会先把这些异常接走，字段级提示一条都跑不到。</p>
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class ApiExceptionHandler {

    /** 消息没写进去：对调用方是"暂时不可用"，可以重试。 */
    @ExceptionHandler(OrderEventPublishException.class)
    public ProblemDetail handlePublishFailure(OrderEventPublishException e) {
        log.error("订单事件投递失败", e);
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "消息投递失败", e.getMessage());
    }

    /** 字段校验失败：detail 说第一个错，errors 把每个字段的原因都带上，调用方不必试错。 */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException e) {
        Map<String, String> errors = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors()
                .forEach(error -> errors.putIfAbsent(error.getField(), error.getDefaultMessage()));
        String detail = e.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + " " + error.getDefaultMessage())
                .findFirst()
                // 只有全局错误（对象级 reject）时没有字段名可拼，退回到全局错误的消息
                .orElseGet(() -> e.getBindingResult().getGlobalErrors().stream()
                        .map(org.springframework.validation.ObjectError::getDefaultMessage)
                        .filter(java.util.Objects::nonNull)
                        .findFirst()
                        .orElse("参数不合法"));
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "参数校验失败", detail);
        if (!errors.isEmpty()) {
            problem.setProperty("errors", errors);
        }
        return problem;
    }

    /** 请求体读不出来：空 body、坏 JSON、字段类型不对（例如 quantity="abc"）。 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleUnreadableBody(HttpMessageNotReadableException e) {
        return problem(HttpStatus.BAD_REQUEST, "请求体无法解析", readableReason(e));
    }

    /** 路径写错：这是 404，不是服务故障。 */
    @ExceptionHandler(NoResourceFoundException.class)
    public ProblemDetail handleNotFound(NoResourceFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "资源不存在", e.getResourcePath());
    }

    /** 方法不支持：顺带告诉调用方哪些方法可用，省一次猜测。 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ProblemDetail handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        return problem(HttpStatus.METHOD_NOT_ALLOWED, "请求方法不支持", "该路径支持：" + e.getSupportedHttpMethods());
    }

    /**
     * 兜底：只接 {@link RuntimeException}。
     *
     * <p>接 {@code Exception} 会把 Spring 的 404/405（继承 {@code ServletException}）也吞进来；
     * 已经是 {@link ErrorResponse} 的异常（例如 {@code ResponseStatusException}）保留它自己的状态码与响应体。</p>
     */
    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<Object> handleUnexpected(RuntimeException e) {
        if (e instanceof ErrorResponse errorResponse) {
            return ResponseEntity.status(errorResponse.getStatusCode()).body(errorResponse.getBody());
        }
        log.error("未预期的异常", e);
        ProblemDetail problem = problem(HttpStatus.INTERNAL_SERVER_ERROR, "Internal Server Error", "服务内部错误，请查看服务端日志");
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(problem);
    }

    /** 从异常链里取一句能给人看的原因，并砍掉 Jackson 的 "at [Source: ...]" 尾巴。 */
    private static String readableReason(Throwable throwable) {
        Throwable current = throwable;
        String message = null;
        while (current != null) {
            if (current.getMessage() != null && !current.getMessage().isBlank()) {
                message = current.getMessage();
            }
            current = current.getCause();
        }
        if (message == null) {
            return "请求体无法解析";
        }
        int sourceIndex = message.indexOf(" at [Source:");
        return (sourceIndex > 0 ? message.substring(0, sourceIndex) : message).strip();
    }

    private ProblemDetail problem(HttpStatusCode status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        return problem;
    }
}