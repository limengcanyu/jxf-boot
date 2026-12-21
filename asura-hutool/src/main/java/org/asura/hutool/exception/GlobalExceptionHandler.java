package org.asura.hutool.exception;

import org.asura.hutool.dto.ApiErrorResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.nio.charset.StandardCharsets;

/**
 * 把"调用方传错了"统一收敛成 400/404/405/406/415，形状都是 {@link ApiErrorResponse}。
 *
 * <p>Hutool 的 {@code DateException}、{@code CryptoException} 都是 {@code RuntimeException} 的子类，
 * 不是 {@code IllegalArgumentException}，不在这里转换的话它们会一路冒到容器变成 500，
 * 让调用方以为服务出故障了。</p>
 *
 * <p>这里不拦 {@code Exception}：真正的问题该继续是 500。但"没拦 Exception"不等于"只拦 400"——
 * 404/405/415 这类框架异常没人接时会落到 Spring 默认响应 {@code {timestamp,status,error,path}}，
 * 与这里的 {@code {error,message}} 是两套形状、{@code error} 还是英文原因短语。所以逐条显式接住。</p>
 *
 * <p>类上必须有 {@code @Order(HIGHEST_PRECEDENCE)}：Boot 自带的 {@code ProblemDetailsExceptionHandler}
 * 也处理这几条，优先级不定就会时中时不中。</p>
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiErrorResponse> handleBadRequest(IllegalArgumentException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiErrorResponse("bad-request", e.getMessage()));
    }

    /**
     * 少传必填参数（{@code GET /api/hutool/mask} 不带 mobile）时，Spring 抛的是
     * {@link MissingServletRequestParameterException}，不是 {@code IllegalArgumentException}。
     * 不接的话状态码虽然是 400，body 却换成 Spring 默认的 {@code {"timestamp","status","error","path"}}，
     * 调用方拿到的和别的错误不是一个结构，也看不出少的是哪个参数。
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiErrorResponse> handleMissingParameter(MissingServletRequestParameterException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiErrorResponse("bad-request", "缺少必填参数: " + e.getParameterName()));
    }

    /** 路径不存在：原来是 Spring 默认响应，{@code error} 是英文 Not Found */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNotFound(NoResourceFoundException e) {
        String path = e.getResourcePath();
        String normalized = path == null || path.isBlank() ? "/" : (path.startsWith("/") ? path : "/" + path);
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ApiErrorResponse("not-found", "资源不存在：" + normalized));
    }

    /** 方法不对：所有接口都是 GET，用 POST/PUT 打过来必须说清楚而不是只回一个英文短语 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        String supported = e.getSupportedHttpMethods() == null || e.getSupportedHttpMethods().isEmpty()
                ? "未知" : e.getSupportedHttpMethods().toString();
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(new ApiErrorResponse("method-not-allowed",
                        "请求方法不支持：" + e.getMethod() + "，该路径支持：" + supported));
    }

    /**
     * Content-Type 不对：415。
     *
     * <p>本模块所有接口都是 GET、没有请求体，所以真实端口打不出来这一条——但这是"当前没有入参"的
     * 巧合，不是设计保证：任何一个接口哪天改成 POST，少一个 {@code Content-Type} 就会落到这里。
     * 其余模块已实证：没人接这条时它会被 {@code Exception} 兜底吞成 500，故照样显式接住，由单测钉形状。</p>
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        String supported = e.getSupportedMediaTypes().isEmpty()
                ? "未知" : e.getSupportedMediaTypes().toString();
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                .body(new ApiErrorResponse("unsupported-media-type",
                        "Content-Type 不支持：" + e.getContentType() + "，该路径支持：" + supported));
    }

    /**
     * Accept 满足不了：406。
     *
     * <p>这条有个特殊之处：{@code /summary/json} 只产出 {@code text/plain}，客户端若只收
     * {@code application/json}，错误响应本身也是 JSON——于是一层层协商失败，实测 body 直接是空的
     * （{@code curl -H 'Accept: text/plain' /api/hutool/summary} 就是这种），调用方只看到 406 与空响应，
     * 会以为是服务挂了。</p>
     *
     * <p>所以这里返回 {@code byte[]}：字节数组能被任何媒体类型写出，内容协商不会再失败，body 一定有内容。
     * JSON 手写是为了不引入第二套序列化路径——消息里只有类型名（{@code text/plain} 之类），没有引号需要转义。</p>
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
