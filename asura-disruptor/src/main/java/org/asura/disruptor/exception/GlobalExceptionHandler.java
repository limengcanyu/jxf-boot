package org.asura.disruptor.exception;

import org.asura.disruptor.dto.ErrorResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.nio.charset.StandardCharsets;

/**
 * 把"调用方传错了"的错统一收敛成 {@link ErrorResponse}（{@code {error, message}}）：
 * 环满 429、参数非法 400、路径不存在 404、动词不对 405、{@code Accept} 满足不了 406、{@code Content-Type} 不对 415。
 *
 * <p>不拦 {@code Exception}：演示模块里真正的服务端错误应该继续是 500，暴露出来，
 * 而不是被一个宽泛的 handler 变成好看的响应。但"不拦 Exception"不等于"只管 400"——
 * 404/405/415 这类框架异常没人接时会落到 Spring 默认响应 {@code {timestamp,status,error,path}}，
 * 与这里的 {@code {error,message}} 是两套形状（实测 {@code GET /api/nope} 回的就是前者），
 * {@code error} 还是英文原因短语。所以逐条显式接住。</p>
 *
 * <p>类上必须有 {@code @Order(HIGHEST_PRECEDENCE)}：Boot 自带的 {@code ProblemDetailsExceptionHandler}
 * 也处理这几条，优先级不定就会时中时不中。</p>
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * 环满：429 + {@code Retry-After}。
     *
     * <p>429 的语义是"现在不行、过一会儿再来"，不带 {@code Retry-After} 时调用方只能自己猜退避间隔：
     * 猜短了继续打满，猜长了消息延迟白白变大。环满通常在几十毫秒内就缓解（消费是单线程但很快），
     * 给 1 秒是偏保守的值——宁可多等一秒，也不要让调用方无间隔重试。
     */
    @ExceptionHandler(BufferFullException.class)
    public ResponseEntity<ErrorResponse> handleBufferFull(BufferFullException e) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, "1")
                .body(new ErrorResponse("buffer-full", e.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> handleBadArgument(IllegalArgumentException e) {
        return ResponseEntity.badRequest()
                .body(new ErrorResponse("bad-request", e.getMessage()));
    }

    /**
     * 请求体缺失或不是合法 JSON。
     *
     * <p>不接的话状态码也是 400，但 body 换成 Spring 默认的 {@code {"timestamp","status","error","path"}}，
     * 调用方按 {@code {"error","message"}} 写的错误处理会拿不到 message，也分不清"少传了 body"
     * 和"JSON 语法错"。
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleUnreadableBody(HttpMessageNotReadableException e) {
        return ResponseEntity.badRequest()
                .body(new ErrorResponse("bad-request", "请求体缺失或不是合法的 JSON"));
    }

    /** 路径不存在：原本是 Spring 默认响应，{@code error} 是英文 {@code Not Found}，还带 {@code timestamp}/{@code path} */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(NoResourceFoundException e) {
        String path = e.getResourcePath();
        // getResourcePath() 前导斜杠是否保留各版本不一致，统一补一个，不能无条件拼（否则会拼出 //api/nope）
        String normalized = path == null || path.isBlank() ? "/" : (path.startsWith("/") ? path : "/" + path);
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("not-found", "资源不存在：" + normalized));
    }

    /** 动词不对：说清楚这个路径支持哪些方法，而不是只回 {@code Method Not Allowed} */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        String supported = e.getSupportedHttpMethods() == null || e.getSupportedHttpMethods().isEmpty()
                ? "未知" : e.getSupportedHttpMethods().toString();
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(new ErrorResponse("method-not-allowed",
                        "请求方法不支持：" + e.getMethod() + "，该路径支持：" + supported));
    }

    /**
     * {@code Content-Type} 不对：415。
     *
     * <p>{@code POST /api/disruptor/messages} 要请求体，这条真端口能打出来
     * （{@code -H 'Content-Type: text/plain'}）。原来它落到 Spring 默认响应，
     * 调用方拿到 {@code {"error":"Unsupported Media Type", ...}}，与其它错误两套形状。</p>
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        String supported = e.getSupportedMediaTypes().isEmpty()
                ? "未知" : e.getSupportedMediaTypes().toString();
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                .body(new ErrorResponse("unsupported-media-type",
                        "Content-Type 不支持：" + e.getContentType() + "，该路径支持：" + supported));
    }

    /**
     * {@code Accept} 满足不了：406。
     *
     * <p>这条容易写成"返回 406 就完了"——实测 {@code curl -H 'Accept: text/plain' /api/disruptor/stats}
     * 拿到的是 <b>406 + 空 body</b>：错误响应本身也要走内容协商，客户端又不收 JSON，于是一层层失败。
     * 调用方只看到 406 和空白，会以为服务挂了。</p>
     *
     * <p>所以返回 {@code byte[]}：字节数组能被任何媒体类型写出，协商不会再失败，body 一定有内容。
     * JSON 手写是为了不引入第二套序列化路径——消息里只有媒体类型名，没有需要转义的字符。</p>
     */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<byte[]> handleNotAcceptable(HttpMediaTypeNotAcceptableException e) {
        String provided = e.getSupportedMediaTypes().isEmpty()
                ? "未知" : e.getSupportedMediaTypes().toString();
        String json = "{\"error\":\"not-acceptable\",\"message\":\"Accept 无法满足：该路径只提供 "
                + provided + "\"}";
        return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE)
                .contentType(MediaType.APPLICATION_JSON)
                .body(json.getBytes(StandardCharsets.UTF_8));
    }
}