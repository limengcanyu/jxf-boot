package org.asura.netty.exception;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

import org.asura.netty.dto.ApiErrorResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 失败路径的统一出口：成功回 {@code SendResult}，失败一律回 {@link ApiErrorResponse}。
 *
 * <p>原来这个模块没有任何 advice，失败路径全是 Spring 默认体
 * {@code {timestamp,status,error,path}}：{@code error} 是英文原因短语，
 * 而控制器里精心写的说明——"服务端 3 秒内没有回包，检查 netty 日志里这条消息是否被路由到"——
 * 作为 {@code ResponseStatusException} 的 reason 被直接丢掉（{@code server.error.include-message}
 * 默认 {@code never}）。调用方只能拿到一个光秃秃的 504。
 *
 * <p>同一个接口两套形状的问题也在这里收口：404/405/415/406 由框架抛出，
 * 不接就是默认体，接住才和业务失败同一套。
 *
 * <p>类上必须 {@code @Order(HIGHEST_PRECEDENCE)}：Boot 自带的 {@code ProblemDetailsExceptionHandler}
 * 也处理 {@code ResponseStatusException} 与这几条框架异常，优先级不定就会时中时不中。
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** 406 的响应体，预先序列化：协商已经失败，这个位置没有可用的消息转换器。 */
    private static final byte[] NOT_ACCEPTABLE_BODY = ("{\"error\":\"not-acceptable\",\"message\":\""
            + "只支持 JSON 响应，请把 Accept 头改为 application/json\"}").getBytes(StandardCharsets.UTF_8);

    /**
     * 控制器里的三类失败（502 发送失败 / 503 被中断 / 504 等回包超时）都是这个异常。
     *
     * <p>状态码照用异常里的，说明取 {@code reason}——这正是原来被丢掉的那句话。
     */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiErrorResponse> handleStatus(ResponseStatusException e) {
        HttpStatusCode status = e.getStatusCode();
        String message = e.getReason() == null || e.getReason().isBlank()
                ? "请求失败：" + status : e.getReason();
        return body(status, codeOf(status), message);
    }

    /** 路径不存在：原来是 {@code {timestamp,status,error:"Not Found",path}} */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNotFound(NoResourceFoundException e) {
        String path = e.getResourcePath();
        String normalized = path == null || path.isBlank() ? "/" : (path.startsWith("/") ? path : "/" + path);
        return body(HttpStatus.NOT_FOUND, "not-found", "资源不存在：" + normalized);
    }

    /** 方法不对：不点名收到的方法、不列出支持哪些，调用方只能猜 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> handleMethod(HttpRequestMethodNotSupportedException e) {
        List<String> supported = e.getSupportedHttpMethods() == null ? List.of()
                : e.getSupportedHttpMethods().stream().map(Objects::toString).toList();
        return body(HttpStatus.METHOD_NOT_ALLOWED, "method-not-allowed",
                "请求方法不支持：" + e.getMethod() + "，该路径支持：" + (supported.isEmpty() ? "未知" : supported));
    }

    /** Content-Type 不对：漏了会被兜底吞成 500 */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> handleMediaType(HttpMediaTypeNotSupportedException e) {
        return body(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "unsupported-media-type",
                "Content-Type 不支持：" + e.getContentType() + "，该路径支持：" + e.getSupportedMediaTypes());
    }

    /** 请求体读不出来（不是 JSON / 类型对不上） */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleNotReadable(HttpMessageNotReadableException e) {
        return body(HttpStatus.BAD_REQUEST, "bad-request", "请求体不是合法的 JSON 或字段类型不匹配");
    }

    /**
     * {@code Accept} 满足不了。
     *
     * <p>必须回字节数组：协商已经失败，返回对象还要再协商一次，结果是空响应。
     */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<byte[]> handleNotAcceptable(HttpMediaTypeNotAcceptableException e) {
        return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE)
                .contentType(MediaType.APPLICATION_JSON)
                .body(NOT_ACCEPTABLE_BODY);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleOther(Exception e) {
        log.error("未预期异常", e);
        return body(HttpStatus.INTERNAL_SERVER_ERROR, "internal-error", "服务器内部错误");
    }

    private static ResponseEntity<ApiErrorResponse> body(HttpStatusCode status, String error, String message) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ApiErrorResponse(error, message));
    }

    /** 常见网关类状态给固定错误码，其余按数字兜底。 */
    private static String codeOf(HttpStatusCode status) {
        return switch (status.value()) {
            case 400 -> "bad-request";
            case 502 -> "bad-gateway";
            case 503 -> "service-unavailable";
            case 504 -> "gateway-timeout";
            default -> "error-" + status.value();
        };
    }
}
