package org.asura.batch.web;

import org.asura.batch.exception.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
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
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import tools.jackson.databind.DatabindException;

/**
 * 统一错误体（RFC 9457 ProblemDetail）。
 *
 * <p>这里曾经是"一半中文、一半英文"：业务异常的 {@code detail} 是中文，{@code title} 却直接取
 * {@link org.springframework.http.HttpStatus#getReasonPhrase()}（"Not Found" / "Conflict"）；
 * 框架自己抛的 404/405/415/406 连 {@code detail} 都是英文原话。
 * 调用方拿到 409 只能读状态码，读不出"这个 job 到底为什么起不来"。
 * 所以三类出口（业务异常、字段校验、框架 4xx）在这里统一成中文，title 由状态码映射。
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ProblemDetail handleApiException(ApiException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(exception.getStatus(), exception.getMessage());
        problem.setTitle(titleOf(exception.getStatus()));
        return problem;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleIllegalArgument(IllegalArgumentException exception) {
        String detail = exception.getMessage() == null || exception.getMessage().isBlank()
                ? "请求参数不合法"
                : exception.getMessage();
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(400), detail);
        problem.setTitle("请求参数不合法");
        return problem;
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception exception) {
        log.error("未预期的异常", exception);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(500), "服务内部错误");
        problem.setTitle("服务端错误");
        return problem;
    }

    /**
     * 框架自己抛的 4xx（路径没匹配、方法不支持、媒体类型不支持/不可接受、路径变量类型不对）也走同一套文案。
     *
     * <p>不覆写这个方法，父类默认实现就是 {@code title=getReasonPhrase()}、{@code detail=异常原文}：
     * 实测 404 回 {@code "No static resource api/nope."}、405 回 {@code "Method 'DELETE' is not supported."}、
     * 415 回 {@code "Content-Type 'text/plain;charset=UTF-8' is not supported."}、
     * {@code GET /api/jobs/executions/abc} 回 {@code "Failed to convert 'executionId' with value: 'abc'"}。
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception exception, Object body, HttpHeaders headers,
            HttpStatusCode statusCode, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(statusCode, detailOf(exception, statusCode));
        problem.setTitle(titleOf(exception, statusCode));
        return ResponseEntity.status(statusCode).headers(headers).body(problem);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "请求参数校验失败");
        problem.setTitle("参数校验失败");
        exception.getBindingResult().getFieldErrors()
                .forEach(error -> problem.setProperty(error.getField(), error.getDefaultMessage()));
        return ResponseEntity.status(status).body(problem);
    }

    /**
     * 请求体读不出来：JSON 语法错、或字段类型不匹配时，父类默认只回 {@code "Failed to read request"}，
     * 调用方看不出错在哪个字段。Jackson 的异常里带着字段路径，取出来平铺成顶层属性，
     * 形状和字段校验失败保持一致。
     */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "请求体无法解析，请检查 JSON 格式与字段类型");
        problem.setTitle("请求体格式错误");
        String field = fieldPathOf(exception);
        if (!field.isEmpty()) {
            problem.setProperty(field, "字段类型不合法");
        }
        return ResponseEntity.status(status).headers(headers).body(problem);
    }

    private static String titleOf(HttpStatusCode statusCode) {
        return titleOf(null, statusCode);
    }

    private static String titleOf(Exception exception, HttpStatusCode statusCode) {
        if (exception instanceof MethodArgumentTypeMismatchException) {
            return "请求参数不合法";
        }
        return switch (statusCode.value()) {
            case 400 -> "请求参数不合法";
            case 404 -> "资源不存在";
            case 405 -> "请求方法不支持";
            case 406 -> "无法满足 Accept";
            case 409 -> "请求冲突";
            case 415 -> "Content-Type 不支持";
            default -> statusCode.is5xxServerError() ? "服务端错误" : "请求无法完成";
        };
    }

    private static String detailOf(Exception exception, HttpStatusCode statusCode) {
        if (exception instanceof MethodArgumentTypeMismatchException mismatch) {
            return "参数 " + mismatch.getName() + " 的值 [" + mismatch.getValue() + "] 类型不合法";
        }
        if (exception instanceof NoResourceFoundException notFound) {
            String path = notFound.getResourcePath();
            return "资源不存在：" + (path.startsWith("/") ? path : "/" + path);
        }
        if (exception instanceof HttpRequestMethodNotSupportedException method) {
            return "请求方法不支持：" + method.getMethod();
        }
        if (exception instanceof HttpMediaTypeNotSupportedException mediaType) {
            return "Content-Type 不支持：" + mediaType.getContentType();
        }
        if (exception instanceof HttpMediaTypeNotAcceptableException) {
            return "Accept 无法满足：该路径只提供 application/json";
        }
        return "请求未能完成：HTTP " + statusCode.value();
    }

    /**
     * 从 Jackson 的异常里取字段路径，拼成 {@code lines[0].unitPriceCents} 这种可读形式。
     *
     * <p>路径为空（语法错，还没开始按字段读）就返回空串，调用方据此决定要不要平铺属性。
     */
    private static String fieldPathOf(HttpMessageNotReadableException exception) {
        if (!(exception.getCause() instanceof DatabindException mapping)) {
            return "";
        }
        StringBuilder path = new StringBuilder();
        for (var reference : mapping.getPath()) {
            String name = reference.getPropertyName();
            if (name != null) {
                if (!path.isEmpty()) {
                    path.append('.');
                }
                path.append(name);
            } else {
                path.append('[').append(reference.getIndex()).append(']');
            }
        }
        return path.toString();
    }
}