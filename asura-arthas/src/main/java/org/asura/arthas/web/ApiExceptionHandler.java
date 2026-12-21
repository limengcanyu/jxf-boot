package org.asura.arthas.web;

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
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import tools.jackson.databind.DatabindException;

/**
 * 统一错误体（RFC 9457）。领域校验抛 {@code IllegalArgumentException}，统一翻 400；
 * 字段级校验错误平铺成顶层属性，前端能直接标红对应输入框。
 *
 * <p>这个模块的错误体曾经是"半中半英"：业务 400 的 {@code detail} 是中文（"请求参数校验失败"），
 * {@code title} 却是框架原话 {@code Bad Request}；框架抛的 404/405/415/406 连 {@code detail} 都是英文。
 * 同一个接口，调用方拿到 400 能读懂、拿到 405 只能读状态码。所以这里把三层出口统一成中文：
 * 领域异常、字段校验、框架 4xx 各有一处入口，全部走 {@link ProblemDetail} 的同一套 title。
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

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
     * 框架自己抛的 4xx（没匹配到资源、方法不支持、媒体类型不支持/不可接受）也走同一套文案。
     *
     * <p>不覆写这个方法，父类默认实现就是 {@code title=getReasonPhrase()}、{@code detail=异常原文}：
     * 实测 404 回 {@code "No static resource api/nope."}、405 回 {@code "Method 'DELETE' is not supported."}、
     * 415 回 {@code "Content-Type 'text/plain;charset=UTF-8' is not supported."}、406 回
     * {@code "Acceptable representations: [...]"}，全是英文。
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception exception, Object body, HttpHeaders headers,
            HttpStatusCode statusCode, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(statusCode, frameworkDetail(exception, statusCode));
        problem.setTitle(titleOf(statusCode));
        return ResponseEntity.status(statusCode).headers(headers).body(problem);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "请求参数校验失败");
        problem.setTitle("参数校验失败");
        exception.getBindingResult().getFieldErrors()
                .forEach(error -> problem.setProperty(error.getField(), error.getDefaultMessage()));
        return ResponseEntity.status(status).headers(headers).body(problem);
    }

    /**
     * 请求体读不出来：JSON 语法错、或字段类型不匹配（{@code 19.99} 给整数字段）。
     *
     * <p>父类默认只回 {@code "Failed to read request"}，调用方看不出是哪一行的哪个字段错了。
     * Jackson 的异常里带着字段路径，取出来平铺成顶层属性，和字段校验的响应形状一致。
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
        return switch (statusCode.value()) {
            case 400 -> "请求参数不合法";
            case 404 -> "资源不存在";
            case 405 -> "请求方法不支持";
            case 406 -> "无法满足 Accept";
            case 415 -> "Content-Type 不支持";
            default -> statusCode.is5xxServerError() ? "服务端错误" : "请求无法完成";
        };
    }

    private static String frameworkDetail(Exception exception, HttpStatusCode statusCode) {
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
     * <p>路径为空（语法错，还没开始按字段读）就返回空串，调用方据此决定要不要平铺属性；
     * 每个 Reference 要么带属性名、要么带下标，所以最后一条分支不再判断下标是否合法——
     * 真出现 {@code -1} 也只是显示成 {@code [-1]}，不影响状态码。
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