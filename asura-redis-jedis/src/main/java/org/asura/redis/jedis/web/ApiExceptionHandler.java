package org.asura.redis.jedis.web;

import org.asura.redis.jedis.exception.CacheMissException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 错误出口（RFC 9457 {@link ProblemDetail}）。
 *
 * <p>补这个类之前，模块里一条 {@code @ExceptionHandler} 都没有，所有错误都落到 Boot 的默认
 * 错误页 {@code {timestamp,status,error,trace,message,path}}：状态码是对的，但
 * <ul>
 *   <li>{@code error} 是英文 {@code Bad Request}，{@code message} 是 Jackson 原文
 *       （{@code Cannot coerce Floating-point value (1.9) to `int` value}），</li>
 *   <li>本机 devtools 默认 {@code include-stacktrace=always}，于是 400 的 body 里带着
 *       完整堆栈——包名、类名、框架版本全泄给调用方，</li>
 *   <li>{@code {"ttlSeconds":-5}} 会打到 Redis 才报 {@code ERR invalid expire time}，
 *       变成 500"服务故障"，调用方会当线上问题去重试和告警。</li>
 * </ul>
 *
 * <p>{@code @Order(HIGHEST_PRECEDENCE)} 也必须写：兜底接的是 {@code Exception}，
 * 不抢在 Boot 自带的 problemdetails 处理器前面，同一个接口的 400 会时而 ProblemDetail、
 * 时而默认错误页。
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /**
     * Jackson 拒绝"小数塞进整型字段"时的措辞，形如
     * {@code Cannot coerce Floating-point value (1.9) to `int` value}。
     *
     * <p>用措辞而不是异常类型来判断：这条链上 Jackson 2 与 3 的类名、包名都不同
     * （{@code tools.jackson.databind.exc} / {@code com.fasterxml.jackson.databind.exc}），
     * 而措辞两边一致。
     */
    private static final Pattern FLOATING_VALUE =
            Pattern.compile("Floating-point value \\((-?\\d+(?:\\.\\d+)?(?:[eE][-+]?\\d+)?)\\)");

    /** 引用链的最后一段：{@code ... CacheEntry["ttlSeconds"]} */
    private static final Pattern LAST_FIELD = Pattern.compile("\\[\"([^\"]+)\"\\]");

    /** 请求体读不出来：JSON 语法错、类型对不上、小数给了整数字段 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail onUnreadable(HttpMessageNotReadableException e) {
        String reason = reasonOf(e);
        log.warn("请求体不可读: {}", reason);

        Matcher floating = FLOATING_VALUE.matcher(reason);
        if (floating.find()) {
            // 关掉 accept-float-as-int 之后，1.9 不会再被静默截成 1；这里把它翻译成客户端看得懂的话
            String field = lastFieldOf(reason);
            String rejected = floating.group(1);
            ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                    "字段 " + field + " 只能是整数，收到小数 " + rejected);
            detail.setTitle("参数类型不对");
            detail.setProperty("field", field);
            detail.setProperty("rejectedValue", rejected);
            return detail;
        }

        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "请求体不是合法的 JSON");
        detail.setTitle("请求体不合法");
        return detail;
    }

    /**
     * 参数本身不合法（如 ttlSeconds 为 0 或负数）。
     *
     * <p>这类错误在 {@code CacheService} 里抛，交给 Redis 之前拦住：负 TTL 会被 Redis 拒绝成
     * 500，0 会被 Spring Data Redis 当成"不过期"——请求成功但缓存永久驻留，客户端无从发现。
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail onIllegalArgument(IllegalArgumentException e) {
        log.warn("参数不合法: {}", e.getMessage());
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
        detail.setTitle("参数不合法");
        return detail;
    }

    /** 路径变量/查询参数类型不对，如 /redis/limit/x?limit=abc */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail onTypeMismatch(MethodArgumentTypeMismatchException e) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "参数 " + e.getName() + " 的值无法解析：" + e.getValue());
        detail.setTitle("参数类型不对");
        detail.setProperty("parameter", e.getName());
        return detail;
    }

    /** 少了必填查询参数 */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ProblemDetail onMissingParameter(MissingServletRequestParameterException e) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "缺少必填参数：" + e.getParameterName());
        detail.setTitle("缺少参数");
        return detail;
    }

    /**
     * 缓存未命中。
     *
     * <p>以前控制器 {@code ResponseEntity.notFound().build()}，状态码 404 但 body 零字节；
     * 统一到这里之后前端拿到的是 {@code {"detail":"缓存未命中：xxx","status":404,"title":"缓存未命中"}}。
     */
    @ExceptionHandler(CacheMissException.class)
    public ProblemDetail onCacheMiss(CacheMissException e) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
        detail.setTitle("缓存未命中");
        detail.setProperty("key", e.key());
        return detail;
    }

    /** 路径不存在 */
    @ExceptionHandler(NoResourceFoundException.class)
    public ProblemDetail onNoResource(NoResourceFoundException e) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND,
                "接口不存在：/" + leadingStripped(e.getResourcePath()));
        detail.setTitle("接口不存在");
        return detail;
    }

    /** 方法不支持，如对只支持 GET 的路径发 POST */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ProblemDetail onMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.METHOD_NOT_ALLOWED,
                "不支持 " + e.getMethod() + " 方法");
        detail.setTitle("请求方法不支持");
        return detail;
    }

    /**
     * Content-Type 不支持，如没带 {@code application/json}。
     *
     * <p>必须显式接：这类是 {@code ServletException} 的子类，不接就落到下面的兜底变成
     * 500"服务器内部错误"，调用方会以为服务挂了——实际只是请求头少了一行。
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ProblemDetail onMediaTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "请用 application/json 提交请求体");
        detail.setTitle("Content-Type 不支持");
        return detail;
    }

    /** 兜底：不把实现细节透给调用方，真实原因进日志 */
    @ExceptionHandler(Exception.class)
    public ProblemDetail onUnexpected(Exception e) {
        log.error("未预期的异常", e);
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                "服务器处理请求时出错，请稍后重试");
        detail.setTitle("服务器内部错误");
        return detail;
    }

    /**
     * 取最内层原因的消息。
     *
     * <p>用 Spring 自带的 {@link org.springframework.core.NestedRuntimeException#getMostSpecificCause()}：
     * 它内部已经做了 cause 链自引用的防护，自己写循环就得额外写一遍这个防护和对应的测试。
     */
    private static String reasonOf(Throwable e) {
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

    /** getResourcePath() 带不带前导斜杠取决于异常在哪构造，统一砍掉再补一个 */
    private static String leadingStripped(String resourcePath) {
        return resourcePath == null ? "" : resourcePath.replaceFirst("^/+", "");
    }
}