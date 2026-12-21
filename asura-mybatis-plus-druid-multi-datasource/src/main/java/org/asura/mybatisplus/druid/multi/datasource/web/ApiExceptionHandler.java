package org.asura.mybatisplus.druid.multi.datasource.web;

import java.util.LinkedHashMap;
import java.util.Map;

import org.asura.mybatisplus.druid.multi.datasource.exception.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 统一异常出口，返回 RFC 9457 {@code application/problem+json}。
 *
 * <p>框架侧的客户端错误（坏 JSON、缺必填参数、路径参数类型不对、方法不支持、路径不存在、
 * Content-Type 不对）各自映射成 4xx：只有 {@code Exception} 兜底时它们会一起变成 500，
 * 调用方会以为服务挂了而重试，而真正的问题在请求本身。
 *
 * <p>{@code title} 一律写中文。{@code ProblemDetail.forStatusAndDetail} 只给 detail，
 * title 由框架按 reason phrase 填成 {@code Not Found} / {@code Method Not Allowed}，
 * 于是同一个响应里出现"标题英文、说明中文"的混排，前端按 title 展示就得维护两套。
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ProblemDetail handleApiException(ApiException e) {
        return problem(e.status(), e.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleIllegalArgument(IllegalArgumentException e) {
        return problem(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleInvalidBody(MethodArgumentNotValidException e) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors()
                .forEach(error -> fieldErrors.putIfAbsent(error.getField(), error.getDefaultMessage()));
        ProblemDetail detail = problem(HttpStatus.BAD_REQUEST, "请求参数校验失败");
        detail.setProperty("errors", fieldErrors);
        return detail;
    }

    /**
     * 请求本身不合法：坏 JSON、缺必填查询参数、路径/查询参数类型不匹配。
     */
    @ExceptionHandler({HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class})
    public ProblemDetail handleBadRequest(Exception e) {
        log.debug("请求不合法：{}", e.getMessage());
        return problem(HttpStatus.BAD_REQUEST, "请求参数不合法");
    }

    /**
     * 请求方法不支持，例如对只声明了 GET 的接口发 PUT。
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ProblemDetail handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        log.debug("请求方法不支持：{}", e.getMessage());
        String supported = e.getSupportedHttpMethods() == null
                ? "未知" : e.getSupportedHttpMethods().toString();
        return problem(HttpStatus.METHOD_NOT_ALLOWED,
                "请求方法不支持: " + e.getMethod() + "，该路径支持: " + supported);
    }

    /**
     * 路径不存在。
     *
     * <p>实测 {@code GET /api/nope} 返回的是 **500「服务内部错误」**：{@code NoResourceFoundException}
     * 继承 {@code ServletException}，没被显式接住就落进 {@code Exception} 兜底。</p>
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ProblemDetail handleNoResource(NoResourceFoundException e) {
        log.debug("路径不存在：{}", e.getResourcePath());
        ProblemDetail detail = problem(HttpStatus.NOT_FOUND, "路径不存在: /" + e.getResourcePath());
        detail.setTitle("路径不存在");
        return detail;
    }

    /**
     * Content-Type 不支持。
     *
     * <p>实测 {@code POST /api/orders} 带 {@code text/plain} 同样是 500：
     * {@code HttpMediaTypeNotSupportedException} 也继承 {@code ServletException}，落进兜底。</p>
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ProblemDetail handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        log.debug("Content-Type 不支持：{}", e.getContentType());
        return problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "Content-Type 不支持: " + e.getContentType() + "，请用 application/json");
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception e) {
        log.error("未预期的异常", e);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "服务内部错误");
    }

    /**
     * 状态码决定 title（中文），调用方给的说明放 detail。
     */
    private static ProblemDetail problem(HttpStatus status, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(titleOf(status));
        return problem;
    }

    private static String titleOf(HttpStatus status) {
        return switch (status.value()) {
            case 400 -> "请求参数不合法";
            case 404 -> "资源不存在";
            case 405 -> "请求方法不支持";
            case 409 -> "资源冲突";
            case 415 -> "Content-Type 不支持";
            default -> status.is5xxServerError() ? "服务内部错误" : "请求失败";
        };
    }
}