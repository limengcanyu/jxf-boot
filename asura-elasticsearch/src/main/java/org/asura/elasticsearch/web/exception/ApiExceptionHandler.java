package org.asura.elasticsearch.web.exception;

import com.fasterxml.jackson.databind.JsonMappingException;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.asura.elasticsearch.exception.ProductNotFoundException;
import org.asura.elasticsearch.exception.ProductSearchException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * RFC 9457（ProblemDetail）统一异常响应。
 *
 * <p>区分五类：找不到 → 404，参数不合法 → 400，请求体读不懂 → 400，ES 执行失败 → 503，兜底 → 500。
 * 不要把 ES 的原始异常信息透给调用方：里面可能带集群地址、索引结构。</p>
 *
 * <p><b>五类必须是同一个响应形状</b>：整改前 {@code @Valid} 失败和 JSON 解析失败走的是 Spring
 * 默认错误体 {@code {timestamp,status,error,path}}，同一个 400 有两种 JSON，而且不说哪个字段错了——
 * 前端只能弹"请求失败"，联调时得翻服务端日志才知道是 {@code price} 漏传。</p>
 */
@RestControllerAdvice
// 必须排在 Boot 自带的 ProblemDetailsExceptionHandler 之前：它也是一个 @ControllerAdvice，
// 且把 MethodArgumentNotValidException / HttpMessageNotReadableException 都声明成了处理器。
// 不写 @Order 时我们的 advice 是 LOWEST_PRECEDENCE，后者的 "Invalid request content." 会先命中，
// 我们精心拼的字段级提示永远跑不到。
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ProductNotFoundException.class)
    public ProblemDetail handleNotFound(ProductNotFoundException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
        problem.setTitle("商品不存在");
        return problem;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleBadRequest(IllegalArgumentException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
        problem.setTitle("搜索条件非法");
        return problem;
    }

    /**
     * 请求体校验失败：把"哪个字段、为什么"拼进 detail，并用 {@code errors} 给出可编程的映射。
     *
     * <p>字段按名字排序，保证同一份错误每次的文案一致（前端展示和断言都依赖这个稳定性）。</p>
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException e) {
        Map<String, String> errors = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors().stream()
                .sorted(Comparator.comparing(FieldError::getField))
                .forEach(error -> errors.putIfAbsent(
                        error.getField(),
                        error.getDefaultMessage() == null ? "不合法" : error.getDefaultMessage()));

        String detail = errors.entrySet().stream()
                .map(entry -> entry.getKey() + ": " + entry.getValue())
                .collect(Collectors.joining("；"));
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, detail.isBlank() ? "请求参数不合法" : detail);
        problem.setTitle("参数校验失败");
        problem.setProperty("errors", errors);
        return problem;
    }

    /**
     * 请求体读不懂：JSON 语法错、字段类型不匹配、枚举值拼错都落这里。
     *
     * <p>根因是可读的业务提示时（例如 {@code sort} 的 {@code @JsonCreator} 抛的
     * {@code IllegalArgumentException}）直接透出；否则只给一句"检查字段类型"，不外漏 Jackson 的栈信息。</p>
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleUnreadable(HttpMessageNotReadableException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, readableReason(e));
        problem.setTitle("请求体无法解析");
        return problem;
    }

    @ExceptionHandler(ProductSearchException.class)
    public ProblemDetail handleSearchFailure(ProductSearchException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.SERVICE_UNAVAILABLE, "搜索服务暂时不可用，请稍后重试");
        problem.setTitle("搜索失败");
        return problem;
    }

    /**
     * 兜底。
     *
     * <p>用 {@code RuntimeException} 而不是 {@code Exception}：Spring 自己的 404
     * （{@code NoResourceFoundException}）、405（{@code HttpRequestMethodNotSupportedException}）
     * 继承的是 {@code ServletException}，收进来会把"路径写错"变成 500。
     * 已经带 {@link ErrorResponse} 的异常（{@code ResponseStatusException} 等）原样保留它自己的状态码。</p>
     */
    @ExceptionHandler(RuntimeException.class)
    public ProblemDetail handleUnexpected(RuntimeException e) {
        if (e instanceof ErrorResponse errorResponse) {
            return errorResponse.getBody();
        }
        log.error("未处理的运行时异常", e);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "请稍后重试");
        problem.setTitle("服务内部错误");
        return problem;
    }

    private static String readableReason(HttpMessageNotReadableException e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof IllegalArgumentException && cause.getMessage() != null) {
                return cause.getMessage();
            }
            if (cause instanceof JsonMappingException mapping && mapping.getOriginalMessage() != null) {
                // Jackson 的原始信息里常带 "through reference chain"，对调用方没有意义，只保留第一句
                String message = mapping.getOriginalMessage();
                int cut = message.indexOf(" at [Source");
                return cut > 0 ? message.substring(0, cut) : message;
            }
        }
        return "请求体不是合法 JSON，或字段类型不匹配（name、category、price、stock 必填）";
    }
}