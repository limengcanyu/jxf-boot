package org.asura.mybatisplus.sharding.jdbc.web;

import java.util.LinkedHashMap;
import java.util.Map;

import org.asura.mybatisplus.sharding.jdbc.exception.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 统一错误出口（RFC 9457 {@link ProblemDetail}）。
 *
 * <p>出口按"调用方该怎么办"分：400 改请求（缺参数 / 类型不对 / 请求体读不出来 / 校验失败）、
 * 404 改 URL、405 改方法、409/404 由业务异常自带，只有 500 才是服务自己出错。</p>
 *
 * <p>两个坑：①只留一个 {@code @ExceptionHandler(Exception.class)} 会把上面这些客户端错误全抬成 500，
 * 调用方拿"改参数就能成功"的请求去无限重试；②不写 {@code @Order} 时 advice 是
 * {@code LOWEST_PRECEDENCE}，Boot 自带的 {@code ProblemDetailsExceptionHandler} 会先接走这些异常，
 * 自己写的字段级提示一次都跑不到。</p>
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ProblemDetail handleApiException(ApiException e) {
        return problem(e.status(), e.status().getReasonPhrase(), e.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleIllegalArgument(IllegalArgumentException e) {
        return problem(HttpStatus.BAD_REQUEST, "Bad Request", e.getMessage());
    }

    /** 缺必填查询参数（例如 `GET /api/orders` 不传 `userId`）。 */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ProblemDetail handleMissingParameter(MissingServletRequestParameterException e) {
        return problem(HttpStatus.BAD_REQUEST, "缺少必要参数", "缺少必要参数：" + e.getParameterName());
    }

    /** 参数类型不对（`userId=abc`、`current=abc`）。 */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        String expected = e.getRequiredType() == null ? "未知类型" : e.getRequiredType().getSimpleName();
        return problem(HttpStatus.BAD_REQUEST, "参数类型不正确",
                "参数 " + e.getName() + " 的值无法解析为 " + expected + "：" + e.getValue());
    }

    /** 请求体读不出来：空 body、坏 JSON、字段类型不对。 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleUnreadableBody(HttpMessageNotReadableException e) {
        return problem(HttpStatus.BAD_REQUEST, "请求体无法解析", readableReason(e));
    }

    /** 路径写错：404，不是服务故障。 */
    @ExceptionHandler(NoResourceFoundException.class)
    public ProblemDetail handleNotFound(NoResourceFoundException e) {
        // 实测 getResourcePath() 不带前导斜杠（回 "api/nope"），统一补上再返回，调用方拿到的是一致的绝对路径
        String path = e.getResourcePath();
        return problem(HttpStatus.NOT_FOUND, "资源不存在", path.startsWith("/") ? path : "/" + path);
    }

    /** 方法写错：405，并列出支持的方法。 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ProblemDetail handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        return problem(HttpStatus.METHOD_NOT_ALLOWED, "请求方法不支持",
                "该路径支持：" + e.getSupportedHttpMethods());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleInvalidBody(MethodArgumentNotValidException e) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors()
                .forEach(error -> fieldErrors.putIfAbsent(error.getField(), error.getDefaultMessage()));
        ProblemDetail detail = problem(HttpStatus.BAD_REQUEST, "请求参数校验失败", "请求参数校验失败");
        detail.setProperty("errors", fieldErrors);
        return detail;
    }

    /**
     * 兜底：只接 {@link RuntimeException}。
     *
     * <p>接 {@code Exception} 会把 Spring 的 404/405（继承 {@code ServletException}）也吞进来；
     * 已经是 {@link ErrorResponse} 的异常保留自己的状态码与响应体。</p>
     */
    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<Object> handleUnexpected(RuntimeException e) {
        if (e instanceof ErrorResponse errorResponse) {
            return ResponseEntity.status(errorResponse.getStatusCode()).body(errorResponse.getBody());
        }
        log.error("未预期的异常", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(
                problem(HttpStatus.INTERNAL_SERVER_ERROR, "Internal Server Error", "服务内部错误"));
    }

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

    private ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        return problem;
    }
}
