package org.asura.caffeine.exception;

import lombok.extern.slf4j.Slf4j;
import org.asura.caffeine.dto.ApiErrorResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 一个形状出口：所有失败响应都是 {@code {error, status, details?}}。
 *
 * <p>三件必须写对的事：
 * <ol>
 *   <li>{@code @Order(HIGHEST_PRECEDENCE)}：不写会被 Boot 自带的 problemdetails 处理器抢先，
 *       于是同一个接口的 400 有时是 {@code {timestamp,status,error,path}}、有时是自己的形状。</li>
 *   <li>404/405 必须显式接：{@code NoResourceFoundException} 与
 *       {@code HttpRequestMethodNotSupportedException} 是 {@code ServletException} 的子类，
 *       落到 {@code Exception} 兜底里会变成 500。</li>
 *   <li>兜底接 {@code Exception} 但只回通用文案：真实原因进日志，不透给调用方——
 *       否则一个内部异常就能把实现细节带出去。</li>
 *   <li>每条响应都显式给 {@code Content-Type: application/json}：不设的话写 body 前还要按
 *       {@code Accept} 协商一次，{@code Accept: application/xml} 时 404 会退化成 500。</li>
 * </ol>
 *
 * <p>业务侧异常只有两种：{@link CacheNotConfiguredException}（缓存空间没配，404）、
 * {@link ResourceNotFoundException}（目标不存在，404）。参数类错误一律走
 * {@link IllegalArgumentException} 或 Bean Validation，映射到 400，不再抛 500。
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * 406 的响应体，预先序列化。
     *
     * <p>这个位置不能交给 Jackson：正是"没有任何可用的消息转换器"才会走到 406。
     */
    private static final byte[] NOT_ACCEPTABLE_BODY =
            "{\"error\":\"not-acceptable\",\"status\":406,\"details\":\"只支持 JSON 响应，请把 Accept 头改为 application/json\"}"
                    .getBytes(StandardCharsets.UTF_8);

    /**
     * Jackson 拒绝"小数塞进整型字段"时的措辞，形如
     * {@code Cannot coerce Floating-point value (0.5) to `int` value}。
     *
     * <p>按措辞而不是异常类型判断：Jackson 2 与 3 的包名不同，措辞一致。
     */
    private static final Pattern FLOATING_VALUE =
            Pattern.compile("Floating-point value \\((-?\\d+(?:\\.\\d+)?(?:[eE][-+]?\\d+)?)\\)");

    /** 引用链的最后一段：{@code ... UserDTO["age"]} */
    private static final Pattern LAST_FIELD = Pattern.compile("\\[\"([^\"]+)\"\\]");

    /** 缓存空间没配：调用方传错了名字，是 404 不是 500 */
    @ExceptionHandler(CacheNotConfiguredException.class)
    public ResponseEntity<ApiErrorResponse> handleNotConfigured(CacheNotConfiguredException e) {
        return body(HttpStatus.NOT_FOUND, "cache-not-configured", e.getMessage());
    }

    /** 用户/商品查不到：同样是 404，但 error 码区分实体 */
    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNotFound(ResourceNotFoundException e) {
        return body(HttpStatus.NOT_FOUND, e.getError(), e.getMessage());
    }

    /** Bean Validation 失败：把"哪个字段错在哪"拼成一句，别只回一个 "Bad Request" */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleInvalid(MethodArgumentNotValidException e) {
        String details = e.getBindingResult().getFieldErrors().stream()
                .map(this::describe)
                .collect(Collectors.joining("; "));
        return body(HttpStatus.BAD_REQUEST, "invalid-argument",
                details.isEmpty() ? "请求参数不合法" : details);
    }

    /** 业务侧主动拒掉的入参问题（如路径 userId 与请求体 userId 不一致） */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiErrorResponse> handleIllegalArgument(IllegalArgumentException e) {
        return body(HttpStatus.BAD_REQUEST, "invalid-argument", e.getMessage());
    }

    /**
     * 请求体读不出来：JSON 语法错、字段类型对不上。
     *
     * <p>{@code userId} 有 {@code @Positive}、{@code age} 有 {@code @Min(0)/@Max(150)}，
     * 但校验发生在反序列化之后：Jackson 默认 {@code ACCEPT_FLOAT_AS_INT=true}，会把
     * {@code -0.5} 截成 0、{@code 150.9} 截成 150，截断后的值恰好都能过校验。
     * 关掉之后 {@code 0.5} 在这里被拒——原来统一回"或字段类型不匹配"，
     * 客户端不知道是哪个字段、也不该去查 JSON 语法。
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleUnreadable(HttpMessageNotReadableException e) {
        String reason = readableReason(e);
        Matcher floating = FLOATING_VALUE.matcher(reason);
        if (floating.find()) {
            return body(HttpStatus.BAD_REQUEST, "integer-required",
                    "字段 " + lastFieldOf(reason) + " 只能是整数，收到小数 " + floating.group(1));
        }
        return body(HttpStatus.BAD_REQUEST, "malformed-json", "请求体不是合法的 JSON，或字段类型不匹配");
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

    /** 路径变量/查询参数类型不对，如 /api/users/abc */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        return body(HttpStatus.BAD_REQUEST, "invalid-argument",
                "参数 " + e.getName() + " 的值无法解析：" + e.getValue());
    }

    /** 少传了必填查询参数 */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiErrorResponse> handleMissingParameter(MissingServletRequestParameterException e) {
        return body(HttpStatus.BAD_REQUEST, "invalid-argument", "缺少必填参数：" + e.getParameterName());
    }

    /** 路径不存在 */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNoResource(NoResourceFoundException e) {
        return body(HttpStatus.NOT_FOUND, "not-found", "路径不存在：/" + e.getResourcePath());
    }

    /** 方法不支持，如对 /api/goods/{id} 发 POST */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        return body(HttpStatus.METHOD_NOT_ALLOWED, "method-not-allowed",
                "请求方法不支持：" + e.getMethod() + "，该路径支持：" + e.getSupportedHttpMethods());
    }

    /** Content-Type 不支持：如带 text/plain 往 JSON 接口里 POST */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        return body(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "unsupported-media-type",
                "Content-Type 不支持：" + e.getContentType() + "，请用 application/json");
    }

    /**
     * Accept 头里没有任何服务端能产出的格式，例如 {@code Accept: application/xml}。
     *
     * <p>这条单独返回字节数组：协商已经失败，再让 Spring 按 Accept 选一次转换器结果一样，
     * 于是它放弃写 body、把请求转成 {@code sendError(500)}。实测改前是
     * {@code HTTP/1.1 500} + {@code Content-Length: 0} —— 一次"客户端不该要 XML"的请求，
     * 被报成服务端故障，告警、重试全都会被触发。
     */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<byte[]> handleNotAcceptable(HttpMediaTypeNotAcceptableException e) {
        return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE)
                .contentType(MediaType.APPLICATION_JSON)
                .body(NOT_ACCEPTABLE_BODY);
    }

    /**
     * 兜底：状态码仍是 500，但不把内部异常信息透给调用方。
     *
     * <p>必须记日志：这条分支把唯一的线索（堆栈）从响应里拿掉了，
     * 再不打日志，500 就成了"客户端看到系统内部错误、服务端日志里什么都没有"。
     * 改前这个方法没有 {@code log.error}，类上也没有 {@code @Slf4j}。
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpected(Exception e) {
        log.error("未预期的异常，已回 500", e);
        return body(HttpStatus.INTERNAL_SERVER_ERROR, "internal-error", "系统内部错误");
    }

    private String describe(FieldError error) {
        return error.getField() + ": " + error.getDefaultMessage();
    }

    /**
     * 所有错误响应的唯一出口。
     *
     * <p>{@code contentType} 不能省：不设的话 Spring 写入前还要按请求的 {@code Accept} 协商一次，
     * 客户端写 {@code Accept: application/xml} 时连 404 的 body 都写不出去，实测
     * {@code handleNotFound} 直接报 {@code Failure in @ExceptionHandler}，404 退化成 500 + 0 字节。
     * 错误响应的格式是自己定的（就是 JSON），不该由调用方的 Accept 决定。
     */
    private ResponseEntity<ApiErrorResponse> body(HttpStatus status, String error, String details) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(ApiErrorResponse.of(error, status, details));
    }
}