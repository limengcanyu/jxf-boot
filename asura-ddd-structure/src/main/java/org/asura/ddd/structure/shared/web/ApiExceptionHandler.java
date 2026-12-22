package org.asura.ddd.structure.shared.web;

import org.asura.ddd.structure.shared.exception.BadRequestException;
import org.asura.ddd.structure.shared.exception.ConflictException;
import org.asura.ddd.structure.shared.exception.DomainException;
import org.asura.ddd.structure.shared.exception.ResourceNotFoundException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Map;

/**
 * 统一错误格式（RFC 9457 problem+json）。
 * <p>
 * 三类领域异常各自映射到固定状态码，不写成 {@code @ExceptionHandler(Exception.class)}：
 * 兜底会把 404、405、415 全部变成 500，还会把内部异常原文回传给调用方。
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Map<Integer, String> FRAMEWORK_TITLES = Map.of(
            400, "请求不合法",
            404, "资源不存在",
            405, "请求方法不支持",
            406, "响应类型不可接受",
            415, "请求体类型不支持");

    @ExceptionHandler(ResourceNotFoundException.class)
    public ProblemDetail handleNotFound(ResourceNotFoundException ex) {
        return problem(HttpStatus.NOT_FOUND, ex);
    }

    @ExceptionHandler(ConflictException.class)
    public ProblemDetail handleConflict(ConflictException ex) {
        return problem(HttpStatus.CONFLICT, ex);
    }

    @ExceptionHandler(BadRequestException.class)
    public ProblemDetail handleBadRequest(BadRequestException ex) {
        return problem(HttpStatus.BAD_REQUEST, ex);
    }

    @ExceptionHandler(DomainException.class)
    public ProblemDetail handleDomain(DomainException ex) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, ex);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
                                                                  HttpHeaders headers,
                                                                  HttpStatusCode status,
                                                                  WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "请求参数校验未通过");
        problem.setTitle("参数校验失败");
        problem.setProperty("errors", ex.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .toList());
        return ResponseEntity.status(status).headers(headers).body(problem);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
                                                                  HttpHeaders headers,
                                                                  HttpStatusCode status,
                                                                  WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "请求体无法解析，请检查 JSON 格式与字段类型");
        problem.setTitle("请求体格式错误");
        return ResponseEntity.status(status).headers(headers).body(problem);
    }

    /**
     * 框架抛的 4xx（没匹配到资源、方法不支持、媒体类型不支持/不可接受）也走同一套文案。
     *
     * <p>不覆写这个方法，父类默认实现就是 {@code title=getReasonPhrase()}、{@code detail=异常原文}：
     * 实测 404 回 {@code "No static resource api/nope."}、405 回 {@code "Method 'PUT' is not supported."}、
     * 415 回 {@code "Content-Type 'text/plain;charset=UTF-8' is not supported."}，标题全是英文，
     * 而业务错误是中文——同一个服务两套语言。
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                             HttpStatusCode statusCode, WebRequest request) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(statusCode, frameworkDetail(ex));
        detail.setTitle(FRAMEWORK_TITLES.getOrDefault(statusCode.value(), "请求失败"));
        return ResponseEntity.status(statusCode).headers(headers).body(detail);
    }

    private static String frameworkDetail(Exception ex) {
        return switch (ex) {
            case HttpRequestMethodNotSupportedException e -> "该接口不支持 %s 方法".formatted(e.getMethod());
            case HttpMediaTypeNotSupportedException e -> "不支持的请求体类型：%s".formatted(e.getContentType());
            case HttpMediaTypeNotAcceptableException e -> "无法产出客户端要求的响应类型";
            case NoResourceFoundException e -> "接口不存在：" + e.getResourcePath();
            default -> "请求不合法";
        };
    }

    private static ProblemDetail problem(HttpStatus status, DomainException ex) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(status, ex.getMessage());
        detail.setTitle(ex.title());
        return detail;
    }
}
