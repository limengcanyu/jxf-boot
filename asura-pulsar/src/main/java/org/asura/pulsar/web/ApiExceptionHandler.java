package org.asura.pulsar.web;

import org.asura.pulsar.exception.OrderEventRejectedException;
import org.asura.pulsar.exception.OrderNotFoundException;
import org.asura.pulsar.exception.OrderPublishException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.nio.charset.StandardCharsets;

/**
 * 统一错误体。用 {@link ProblemDetail}（RFC 9457）而不是自定义结构：
 * 客户端和网关已经认识 {@code status}/{@code title}/{@code detail} 这套字段。
 *
 * <p>但业务异常用这套形状，框架异常不会自动跟着——没人接的 404/405/415 与请求体解析失败
 * 会落到 Spring 默认响应 {@code {timestamp,status,error,path}}，{@code error} 还是英文
 * {@code Not Found}、{@code Bad Request}；406 更是空 body（错误响应自身也要内容协商）。
 * 所以这几类逐条显式接住，形状与业务错误对齐。</p>
 *
 * <p>{@code @Order(HIGHEST_PRECEDENCE)} 是必须的：Boot 自带的 {@code ProblemDetailsExceptionHandler}
 * 也处理这几条，优先级不定就会时中时不中。</p>
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(OrderEventRejectedException.class)
    ProblemDetail onRejected(OrderEventRejectedException e) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
        detail.setTitle("订单事件不合法");
        return detail;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail onInvalidRequest(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + " " + error.getDefaultMessage())
                .reduce((left, right) -> left + "; " + right)
                .orElse("请求参数不合法");
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, message);
        detail.setTitle("请求参数不合法");
        return detail;
    }

    @ExceptionHandler(OrderNotFoundException.class)
    ProblemDetail onNotFound(OrderNotFoundException e) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
        detail.setTitle("订单不存在");
        return detail;
    }

    /**
     * broker 不可用返回 503 而不是 500：这是临时性故障，客户端应当重试，
     * 500 会让调用方以为是自己的请求有问题。
     */
    @ExceptionHandler(OrderPublishException.class)
    ProblemDetail onPublishFailure(OrderPublishException e) {
        log.error("发布订单事件失败", e);
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "消息中间件暂时不可用，请稍后重试");
        detail.setTitle("发送失败");
        return detail;
    }

    /** 路径不存在：原本是 Spring 默认响应（`{timestamp,status,error,path}`、`error` 是英文） */
    @ExceptionHandler(NoResourceFoundException.class)
    ProblemDetail onUnknownPath(NoResourceFoundException e) {
        // getResourcePath() 前导斜杠是否保留各版本不一致，统一补一个，不能无条件拼（否则会拼出 //api/x）
        String path = e.getResourcePath();
        String normalized = path == null || path.isBlank() ? "/" : (path.startsWith("/") ? path : "/" + path);
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "资源不存在：" + normalized);
        detail.setTitle("资源不存在");
        return detail;
    }

    /** 动词不对：说清楚这个路径支持哪些方法，而不是只回一个英文短语 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ProblemDetail onMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        String supported = e.getSupportedHttpMethods() == null || e.getSupportedHttpMethods().isEmpty()
                ? "未知" : e.getSupportedHttpMethods().toString();
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.METHOD_NOT_ALLOWED,
                "请求方法不支持：" + e.getMethod() + "，该路径支持：" + supported);
        detail.setTitle("请求方法不支持");
        return detail;
    }

    /** Content-Type 不对：点名收到的类型与这个路径接受哪些 */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ProblemDetail onMediaTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        String supported = e.getSupportedMediaTypes().isEmpty()
                ? "未知" : e.getSupportedMediaTypes().toString();
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "Content-Type 不支持：" + e.getContentType() + "，该路径支持：" + supported);
        detail.setTitle("Content-Type 不支持");
        return detail;
    }

    /**
     * 请求体缺失或不是合法 JSON。
     *
     * <p>不接的话状态码同样是 400，但形状是 Spring 默认的 {@code {timestamp,status,error:"Bad Request",path}}，
     * 与参数校验失败的 400（{@code {title,detail,status}}）不是一套——同样是"客户端传错了"，
     * 调用方按 400 写的分支却要认两种结构。
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail onUnreadableBody(HttpMessageNotReadableException e) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "请求体缺失或不是合法的 JSON");
        detail.setTitle("请求体不合法");
        return detail;
    }

    /**
     * {@code Accept} 满足不了：406。
     *
     * <p>实测 {@code curl -H 'Accept: text/plain' /api/stats} 是 <b>406 + 空 body</b>：
     * 错误响应自己也要走内容协商，客户端不收 JSON 就一层层失败。所以这里返回 {@code byte[]}——
     * 字节数组能被任何媒体类型写出，协商不会再失败。JSON 手写是为了不引入第二套序列化路径，
     * 消息里只有媒体类型名，没有需要转义的字符。</p>
     */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    ResponseEntity<byte[]> onNotAcceptable(HttpMediaTypeNotAcceptableException e) {
        String provided = e.getSupportedMediaTypes().isEmpty()
                ? "未知" : e.getSupportedMediaTypes().toString();
        String json = "{\"type\":\"about:blank\",\"title\":\"无法满足 Accept\",\"status\":406,"
                + "\"detail\":\"Accept 无法满足：该路径只提供 " + provided + "\"}";
        return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE)
                .contentType(MediaType.APPLICATION_JSON)
                .body(json.getBytes(StandardCharsets.UTF_8));
    }
}