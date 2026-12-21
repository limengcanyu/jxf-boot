package org.asura.custom.starter.test.web;

import org.asura.custom.starter.test.exception.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.lang.Nullable;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * 统一错误响应。
 *
 * <p>用 {@link ProblemDetail}（RFC 9457）而不是自定义 {@code {code,message}}：
 * Spring 6.1+ 原生支持，客户端和网关都能按标准字段读。
 *
 * <p>继承 {@link ResponseEntityExceptionHandler} 是这份 advice 的第二个职责：只写业务异常分支时，
 * 框架层的 404/405/415/406/400(报文不可读) 全都会被交给容器 {@code /error}，于是同一个服务出现两种形状——
 * 一条是 problem+json，另一条是 {@code {"timestamp","error":"Unsupported Media Type",
 * "trace":"…整条堆栈…"}}。这里把两类都收进同一套：标题固定中文、补 {@code type}/{@code instance}、
 * 显式声明 {@code application/problem+json}，并且不把异常 message（可能含内部地址、解析细节）回给调用方。
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /** 标题固定为中文：{@code getReasonPhrase()} 是给日志看的英文短语，不该出现在面向调用方的契约里。 */
    private static final Map<Integer, String> TITLES = Map.of(
            400, "请求不合法",
            404, "资源不存在",
            405, "请求方法不支持",
            406, "响应类型不可接受",
            415, "请求体类型不支持",
            500, "服务内部错误",
            503, "依赖服务不可用");

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ProblemDetail> handleApiException(ApiException exception, ServletWebRequest request) {
        return respond(problem(exception.status(), exception.getMessage(), request));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> handleIllegalArgument(IllegalArgumentException exception,
                                                               ServletWebRequest request) {
        // 参数类的 message 是调用方自己传错导致的，回给它有助于排查（不涉及内部地址/SQL）
        return respond(problem(HttpStatus.BAD_REQUEST, exception.getMessage(), request));
    }

    /** api-key 没配属于"依赖没就绪"，重试或补齐配置即可，因此是 503 而不是 500。 */
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ProblemDetail> handleIllegalState(IllegalStateException exception, ServletWebRequest request) {
        log.warn("依赖未就绪：{}", exception.getMessage());
        return respond(problem(HttpStatus.SERVICE_UNAVAILABLE, exception.getMessage(), request));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception e, ServletWebRequest request) {
        // 只记日志、不回给调用方：异常 message 里常有下游地址、报文片段、甚至凭据
        log.error("未预期的服务端异常：{}", e.toString(), e);
        return respond(problem(HttpStatus.INTERNAL_SERVER_ERROR, "服务内部错误", request));
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, @Nullable Object body,
                                                             HttpHeaders headers, HttpStatusCode statusCode,
                                                             WebRequest request) {
        ProblemDetail detail = problem(statusCode, describe(ex),
                request instanceof ServletWebRequest servlet ? servlet : null);
        return ResponseEntity.status(statusCode).headers(headers)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(detail);
    }

    private static String describe(Exception ex) {
        return switch (ex) {
            case HttpRequestMethodNotSupportedException e ->
                    "该接口只支持 %s，收到 %s".formatted(join(e.getSupportedMethods() == null ? null
                            : Arrays.asList(e.getSupportedMethods())), e.getMethod());
            case HttpMediaTypeNotSupportedException e ->
                    "请求体只接受 application/json/application/*+json，收到 %s".formatted(e.getContentType());
            case HttpMediaTypeNotAcceptableException e -> "客户端不接受服务端能产出的任何类型：%s"
                    .formatted(join(e.getSupportedMediaTypes() == null ? null
                            : e.getSupportedMediaTypes().stream().map(String::valueOf).toList()));
            // 解析器的原始 message 会带上报文片段与类名，这里只给一句可执行的提示
            case HttpMessageNotReadableException e -> "请求体不是合法 JSON，请检查字段名与引号";
            case null, default -> null;
        };
    }

    private static String join(List<String> values) {
        return values == null || values.isEmpty() ? "（未声明）" : String.join("/", values);
    }

    private static ProblemDetail problem(HttpStatusCode status, @Nullable String detailMessage,
                                         @Nullable ServletWebRequest request) {
        ProblemDetail detail = ProblemDetail.forStatus(status);
        detail.setTitle(TITLES.getOrDefault(status.value(), "请求失败"));
        if (detailMessage != null) {
            detail.setDetail(detailMessage);
        }
        // forStatus 给的 type 是 about:blank，显式写一遍，免得有人以为"没设置就是没类型"
        detail.setType(URI.create("about:blank"));
        if (request != null) {
            detail.setInstance(URI.create(request.getRequest().getRequestURI()));
        }
        return detail;
    }

    private static ResponseEntity<ProblemDetail> respond(ProblemDetail detail) {
        return ResponseEntity.status(detail.getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(detail);
    }
}