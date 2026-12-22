package org.asura.tree.exception;

import org.asura.tree.dto.ApiErrorResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * 四类客户端错误的统一出口：请求体读不出来（400）、路径不存在（404）、方法不对（405）、类型不对（415）。
 *
 * <p>不处理时 Jackson 的原始消息会带上完全限定类名、字节偏移和 {@code StreamReadFeature} 这类内部开关名，
 * 空 body 时甚至会把 controller 的完整方法签名打在 message 里；而 404/405/415 会落到 Spring 默认响应，
 * 形状是 {@code {timestamp,status,error,path}}、{@code error} 还是英文 {@code Not Found} ——
 * 与这里的 400 是两套形状，前端得写两个分支。所以四条都收进来，统一成 {@link ApiErrorResponse}。</p>
 *
 * <p>每条响应都显式带 {@code Content-Type: application/json}：{@code Accept} 不兼容时，
 * 不设类型的错误体会写不出去，只剩一个空响应。
 *
 * <p>类上必须 {@code @Order(HIGHEST_PRECEDENCE)}：Boot 自带的 {@code ProblemDetailsExceptionHandler}
 * 也处理这几条，优先级不定就会时中时不中（其余模块已踩过）。</p>
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** " at [Source: ...]" 起的所有内容，含其后的解析位置与引用链 */
    private static final Pattern SOURCE_LOCATION = Pattern.compile("\\s*at \\[Source:.*$", Pattern.DOTALL);

    /** Jackson 把根因包在 "(error: ...)" 里，外层描述是重复的 */
    private static final Pattern WRAPPED_ERROR = Pattern.compile("^.*?\\(error: (.*)\\)$", Pattern.DOTALL);

    /** 406 的响应体，预先序列化：这个位置没有可用的消息转换器。 */
    private static final byte[] NOT_ACCEPTABLE_BODY =
            "{\"error\":\"not-acceptable\",\"message\":\"只支持 JSON 响应，请把 Accept 头改为 application/json\"}"
                    .getBytes(StandardCharsets.UTF_8);

    /** 报文本身不是合法 JSON，或者形状对不上（该给对象给了数组） */
    private static final String INVALID_JSON = "请求体不是合法的 JSON 或字段类型不匹配";

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleNotReadable(HttpMessageNotReadableException e) {
        return body(HttpStatus.BAD_REQUEST, "bad-request", readableReason(e));
    }

    /** 路径不存在：原来是 Spring 默认响应，{@code error} 是英文 Not Found */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNotFound(NoResourceFoundException e) {
        String path = e.getResourcePath();
        String normalized = path == null || path.isBlank() ? "/" : (path.startsWith("/") ? path : "/" + path);
        return body(HttpStatus.NOT_FOUND, "not-found", "资源不存在：" + normalized);
    }

    /** 方法不对：必须点名收到的方法并列出该路径支持哪些，否则调用方只能猜 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        String supported = e.getSupportedHttpMethods() == null || e.getSupportedHttpMethods().isEmpty()
                ? "未知" : e.getSupportedHttpMethods().toString();
        return body(HttpStatus.METHOD_NOT_ALLOWED, "method-not-allowed",
                "请求方法不支持：" + e.getMethod() + "，该路径支持：" + supported);
    }

    /** Content-Type 不对：这条最容易漏，漏了就被兜底吞成 500（其余模块已踩过） */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        String supported = e.getSupportedMediaTypes().isEmpty()
                ? "未知" : e.getSupportedMediaTypes().toString();
        return body(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "unsupported-media-type",
                "Content-Type 不支持：" + e.getContentType() + "，该路径支持：" + supported);
    }

    /**
     * Accept 里没有任何服务端能产出的格式，例如 {@code Accept: application/xml}。
     *
     * <p>这条必须返回字节数组：协商已经失败，处理器再返回 {@code ResponseEntity<ApiErrorResponse>}
     * 仍然会被协商一次，结果是 {@code Content-Length: 0} 的空响应——调用方连"是我不该要 XML"都读不出来。
     * 响应头里已有具体媒体类型时，Spring 直接拿它选转换器，不再协商。
     */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<byte[]> handleNotAcceptable(HttpMediaTypeNotAcceptableException e) {
        return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE)
                .contentType(MediaType.APPLICATION_JSON)
                .body(NOT_ACCEPTABLE_BODY);
    }

    private static String readableReason(HttpMessageNotReadableException e) {
        Throwable cause = e.getMostSpecificCause();
        String message = cause == null ? null : cause.getMessage();
        if (message == null || message.isBlank()) {
            return "请求体不能为空或格式不合法";
        }
        if (message.startsWith("Required request body is missing")) {
            return "请求体不能为空";
        }
        if (isJacksonFailure(cause)) {
            // 走到这里的都是 Jackson 自己的英文诊断，形如
            // "Unexpected character ('b' (code 98)): was expecting double-quote to start property name"
            // 或 "Cannot deserialize value of type `...TreeCriteria` from Array value (token `JsonToken.START_ARRAY`)"。
            // 里面的 code / token 名对调用方毫无用处，逐句翻译也不可能穷尽，统一成一句中文。
            return INVALID_JSON;
        }

        String cleaned = SOURCE_LOCATION.matcher(message).replaceAll("");
        cleaned = WRAPPED_ERROR.matcher(cleaned).replaceAll("$1");
        cleaned = cleaned.trim();
        return cleaned.isEmpty() ? "报文格式不合法" : cleaned;
    }

    /**
     * 所有错误响应的唯一出口，统一带 {@code Content-Type: application/json}。
     *
     * <p>不设的话 Spring 写 body 前还要按请求的 {@code Accept} 协商一次，
     * 客户端写 {@code Accept: application/xml} 时四条出口全部变成 {@code Content-Length: 0}：
     * 实测 404/405/415/400 的状态码还在，body 一个字都没有。错误响应的格式是自己定的，不看调用方。
     */
    private ResponseEntity<ApiErrorResponse> body(HttpStatus status, String error, String message) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ApiErrorResponse(error, message));
    }

    /**
     * 判断根因是不是 Jackson 抛的。
     *
     * <p>不直接 {@code instanceof tools.jackson.core.JacksonException}：Boot 4 的报文转换已经换成
     * Jackson 3（{@code tools.jackson}），但这条 classpath 上还留着 Jackson 2（jjwt 等在用），
     * 两个包的异常都可能出现在这里。按包名前缀沿着父类走一遍，比绑定某一个大版本更稳。</p>
     */
    private static boolean isJacksonFailure(Throwable cause) {
        for (Class<?> type = cause.getClass(); type != null; type = type.getSuperclass()) {
            String name = type.getName();
            if (name.startsWith("tools.jackson.") || name.startsWith("com.fasterxml.jackson.")) {
                return true;
            }
        }
        return false;
    }
}
