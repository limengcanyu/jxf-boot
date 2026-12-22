package org.asura.rocketmq.web;

import org.asura.rocketmq.exception.ParcelNotFoundException;
import org.asura.rocketmq.exception.TracePublishException;
import org.asura.rocketmq.exception.TraceRejectedException;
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
import tools.jackson.core.JacksonException;
import tools.jackson.databind.exc.InvalidFormatException;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 统一错误体，用 {@link ProblemDetail}（RFC 9457）。
 *
 * <p>状态码的划分是有意的：请求本身有问题（400/404）和中间件不可用（503）要分开，
 * 后者调用方应该重试，前者重试多少次都没用。</p>
 *
 * <p>但"自己抛的"这几类用 ProblemDetail，框架抛的 404/405/415/406 不会自动跟着：
 * 没人接时落到 Spring 默认响应 {@code {timestamp,status,error,path}}，{@code error} 是英文
 * {@code Not Found}、{@code Unsupported Media Type}；406 更是空 body。所以逐条显式接住。</p>
 *
 * <p>{@code @Order(HIGHEST_PRECEDENCE)} 是必须的：Boot 自带的 {@code ProblemDetailsExceptionHandler}
 * 也处理这几条，优先级不定就会时中时不中。</p>
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class ApiExceptionHandler {

    /**
     * Jackson 拒绝"小数塞进整型字段"时的措辞，形如
     * {@code Cannot coerce Floating-point value (1.9) to `int` value}。
     */
    private static final Pattern FLOATING_VALUE =
            Pattern.compile("Floating-point value \\((-?\\d+(?:\\.\\d+)?(?:[eE][-+]?\\d+)?)\\)");

    /** 引用链的最后一段：{@code ... TraceRecordRequest["sequence"]} */
    private static final Pattern LAST_FIELD = Pattern.compile("\\[\"([^\"]+)\"\\]");

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(TraceRejectedException.class)
    ProblemDetail onRejected(TraceRejectedException e) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
        detail.setTitle("轨迹不合法");
        return detail;
    }

    @ExceptionHandler(ParcelNotFoundException.class)
    ProblemDetail onNotFound(ParcelNotFoundException e) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
        detail.setTitle("运单不存在");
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

    /**
     * 请求体读不出来。
     *
     * <p>这里原本对所有原因都回同一句"请求体无法解析，请检查 JSON 结构与 status 取值"。
     * 实测把 {@code status} 传成 {@code BOGUS} 得到的也是这句 —— 调用方知道"有问题"，
     * 但不知道<b>该填什么</b>，只能去翻文档或源码。枚举取值恰恰是最容易列出合法值的场景：
     * 从 Jackson 的 {@link InvalidFormatException} 里拿字段名、收到的值、目标枚举，
     * 就能直接回"参数 status 的取值不合法：BOGUS，只接受：PICKED_UP, IN_TRANSIT, ..."。</p>
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail onUnreadable(HttpMessageNotReadableException e) {
        if (e.getMostSpecificCause() instanceof InvalidFormatException invalid
                && invalid.getTargetType() != null && invalid.getTargetType().isEnum()) {
            String field = fieldName(invalid);
            Object rejected = invalid.getValue();
            String allowed = Arrays.stream(invalid.getTargetType().getEnumConstants())
                    .map(String::valueOf)
                    .collect(Collectors.joining(", "));
            ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                    "参数 " + field + " 的取值不合法：" + rejected + "，只接受：" + allowed);
            detail.setTitle("参数取值不合法");
            detail.setProperty("parameter", field);
            detail.setProperty("rejectedValue", rejected);
            return detail;
        }
        // 小数给了整数字段：sequence 是 @Positive Integer、occurredAtEpochMilli 是 @Positive Long。
        // Jackson 默认 ACCEPT_FLOAT_AS_INT=true 会把 1.9 静默截成 1，关掉后在这里被拒；
        // 但如果继续落到下面那条"不是合法的 JSON"，客户端会去查括号而不是看字段。
        String reason = readableReason(e);
        Matcher floating = FLOATING_VALUE.matcher(reason);
        if (floating.find()) {
            String field = lastFieldOf(reason);
            ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                    "字段 " + field + " 只能是整数，收到小数 " + floating.group(1));
            detail.setTitle("参数类型不对");
            detail.setProperty("field", field);
            detail.setProperty("rejectedValue", floating.group(1));
            return detail;
        }

        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "请求体缺失或不是合法的 JSON");
        detail.setTitle("请求体不合法");
        return detail;
    }

    /**
     * 取最内层原因的消息。
     *
     * <p>用 Spring 自带的 {@link org.springframework.core.NestedRuntimeException#getMostSpecificCause()}：
     * 它内部已经做了 cause 链自引用的防护，自己写循环就得额外写一遍这个防护和对应的测试。
     */
    private static String readableReason(Throwable e) {
        Throwable root = ((org.springframework.core.NestedRuntimeException) e).getMostSpecificCause();
        return root.getMessage() == null ? "" : root.getMessage();
    }

    /** 引用链里最后一个字段名；拿不到就说"该字段"，不编一个 */
    private static String lastFieldOf(String reason) {
        Matcher matcher = LAST_FIELD.matcher(reason);
        String field = null;
        while (matcher.find()) {
            field = matcher.group(1);
        }
        return field == null ? "该字段" : field;
    }

    /** Jackson 的路径是「字段(索引)」的链，取最后一个非空属性名；拿不到就说"未知"而不是编一个。 */
    private static String fieldName(JacksonException e) {
        return e.getPath().stream()
                .map(JacksonException.Reference::getPropertyName)
                .filter(name -> name != null && !name.isBlank())
                .reduce((left, right) -> right)
                .orElse("未知");
    }

    /**
     * broker 不可用返回 503 而不是 500：发送失败几乎总是临时性的，
     * 500 会让调用方以为是自己的请求有问题而放弃重试。
     */
    @ExceptionHandler(TracePublishException.class)
    ProblemDetail onPublishFailure(TracePublishException e) {
        log.error("发送轨迹失败", e);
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
     * {@code Accept} 满足不了：406。
     *
     * <p>实测 {@code curl -H 'Accept: text/plain' /api/stats} 是 <b>406 + 空 body</b>：
     * 错误响应自己也要走内容协商，客户端不收 JSON 就一层层失败。所以返回 {@code byte[]}——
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
