package org.asura.completablefuture.controller;

import org.asura.completablefuture.dto.AsyncErrorResponse;
import org.asura.completablefuture.exception.AsyncTaskException;
import org.asura.completablefuture.exception.AsyncTimeoutException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.nio.charset.StandardCharsets;

/**
 * 把编排层的两类异常翻成网关语义的状态码，并把框架自己抛的 4xx 收进同一套 {@link AsyncErrorResponse}。
 *
 * <p>聚合接口自己不产生业务错误，它的失败都是"下游不配合"：
 * 超时是 504，下游报错是 502。让它们冒成 500 会把责任误算到本服务头上，
 * 调用方也没法按状态码决定是重试还是降级。</p>
 *
 * <p>但"只接这两类业务异常"会留下另一半问题：{@code /api/products/abc} 这类路径参数类型不匹配、
 * 路径写错、动词用错，都会落到 Spring 默认响应 {@code {timestamp,status,error,path}}——
 * 与 {@code {code,message}} 是两套形状，{@code error} 还是英文 {@code Bad Request}，并且
 * <b>不说是哪个参数错了</b>。所以这里逐条显式接住。</p>
 *
 * <p>类上必须有 {@code @Order(HIGHEST_PRECEDENCE)}：Boot 自带的 {@code ProblemDetailsExceptionHandler}
 * 也处理这几条，优先级不定就会时中时不中。</p>
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class AsyncExceptionHandler {

    @ExceptionHandler(AsyncTimeoutException.class)
    public ResponseEntity<AsyncErrorResponse> onTimeout(AsyncTimeoutException error) {
        return ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT)
                .body(new AsyncErrorResponse("ASYNC_TIMEOUT", error.getMessage()));
    }

    @ExceptionHandler(AsyncTaskException.class)
    public ResponseEntity<AsyncErrorResponse> onTaskFailure(AsyncTaskException error) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(new AsyncErrorResponse("ASYNC_TASK_FAILED", error.getMessage()));
    }

    /**
     * 路径参数类型不对：{@code /api/products/abc}，或超出 {@code Long} 范围的 20 位数字。
     *
     * <p>不接时是 400 但响应体是默认那套，正文里只有一个 {@code Bad Request}——
     * 调用方看不出是自己拼错了 id。这里点名参数、收到的值与期望的类型。</p>
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<AsyncErrorResponse> onTypeMismatch(MethodArgumentTypeMismatchException error) {
        String required = error.getRequiredType() == null ? "未知" : error.getRequiredType().getSimpleName();
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new AsyncErrorResponse("BAD_REQUEST",
                        "参数 " + error.getName() + " 需要 " + required + " 类型，收到的是 " + error.getValue()));
    }

    /** 路径不存在 */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<AsyncErrorResponse> onNotFound(NoResourceFoundException error) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new AsyncErrorResponse("NOT_FOUND", "资源不存在：" + path(error)));
    }

    /** 路径存在但动词不对 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<AsyncErrorResponse> onMethodNotSupported(HttpRequestMethodNotSupportedException error) {
        String supported = supportedMethods(error);
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(new AsyncErrorResponse("METHOD_NOT_ALLOWED",
                        "请求方法不支持：" + error.getMethod() + "，该路径支持：" + supported));
    }

    /** Content-Type 不在接受范围。本模块只有 GET，真端口打不出来，由单测钉形状 */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<AsyncErrorResponse> onMediaTypeNotSupported(HttpMediaTypeNotSupportedException error) {
        String supported = error.getSupportedMediaTypes().isEmpty()
                ? "未知" : error.getSupportedMediaTypes().toString();
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                .body(new AsyncErrorResponse("UNSUPPORTED_MEDIA_TYPE",
                        "Content-Type 不支持：" + error.getContentType() + "，该路径支持：" + supported));
    }

    /**
     * Accept 满足不了：406。
     *
     * <p>返回 {@code byte[]} 而不是 {@code AsyncErrorResponse}：客户端只收非 JSON 类型时，
     * 错误响应自身的内容协商会二次失败，框架就把 body 写空了，调用方只看到 406 与空响应，
     * 会以为是服务挂了。字节数组能被任意媒体类型写出，body 一定非空。</p>
     */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<byte[]> onNotAcceptable(HttpMediaTypeNotAcceptableException error) {
        String provided = error.getSupportedMediaTypes().isEmpty()
                ? "未知" : error.getSupportedMediaTypes().toString();
        String json = "{\"code\":\"NOT_ACCEPTABLE\",\"message\":\"Accept 无法满足：该路径只提供 "
                + provided + "\"}";
        return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE)
                .contentType(MediaType.APPLICATION_JSON)
                .body(json.getBytes(StandardCharsets.UTF_8));
    }

    private static String supportedMethods(HttpRequestMethodNotSupportedException error) {
        if (error.getSupportedHttpMethods() == null) {
            return "未知";
        }
        return error.getSupportedHttpMethods().isEmpty() ? "未知"
                : String.join(", ", error.getSupportedHttpMethods().stream().map(HttpMethod::name).toList());
    }

    /** {@code getResourcePath()} 的前导斜杠取决于构造时传了什么，先判有没有再补 */
    private static String path(NoResourceFoundException error) {
        String resourcePath = error.getResourcePath();
        if (resourcePath == null || resourcePath.isBlank()) {
            return "该路径";
        }
        return resourcePath.startsWith("/") ? resourcePath : "/" + resourcePath;
    }
}