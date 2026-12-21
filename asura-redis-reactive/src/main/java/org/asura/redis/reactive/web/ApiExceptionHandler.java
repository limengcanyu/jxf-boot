package org.asura.redis.reactive.web;

import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.asura.redis.reactive.exception.SessionNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.core.MethodParameter;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import io.lettuce.core.RedisCommandExecutionException;
import org.springframework.data.redis.serializer.SerializationException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.reactive.resource.NoResourceFoundException;
import org.springframework.web.server.MethodNotAllowedException;
import org.springframework.web.server.NotAcceptableStatusException;
import org.springframework.web.server.ServerWebInputException;
import org.springframework.web.server.UnsupportedMediaTypeStatusException;

/**
 * 全部错误都走同一套 RFC 7807 信封。
 *
 * <p>本项目跑在 Netty 上（WebFlux），框架自己的 4xx 不是 MVC 那套异常：
 * 路径不存在是 {@link NoResourceFoundException}、方法不对是 {@link MethodNotAllowedException}、
 * 内容类型不对是 {@link UnsupportedMediaTypeStatusException}、Accept 协商失败是
 * {@link NotAcceptableStatusException}、请求体读不出来是 {@link ServerWebInputException}。
 * 不逐个接住的话，它们会落到 Boot 的默认错误体 {@code {timestamp,path,status,error}}——
 * 和业务错误的 {@code problem+json} 是两套形状，{@code error} 还是英文。</p>
 *
 * <p>{@code @Order(HIGHEST_PRECEDENCE)} 是必须的：容器里还有
 * {@code WebFluxResponseStatusExceptionHandler}，谁先处理这些框架异常并不确定。</p>
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /** 框架的路径不存在消息：{@code No static resource api/nope for request '...'}。 */
    private static final Pattern NO_STATIC_RESOURCE =
            Pattern.compile("No static resource (.+?) for request");

    @ExceptionHandler(SessionNotFoundException.class)
    public ProblemDetail onSessionNotFound(SessionNotFoundException error) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, error.getMessage());
        detail.setTitle("会话不存在");
        detail.setProperty("code", "SESSION_NOT_FOUND");
        return detail;
    }

    /**
     * Redis 里的值反序列化不回来（不是 JSON、是别的类型、旧格式）。
     *
     * <p>这是<b>数据</b>的问题，不是请求的问题，所以不能混进 400；但也不能让它走默认的
     * 白板 500——两边都拿不到任何线索。给一个 500 + 明确 code，并在 detail 里写清恢复方式。
     * 会话这一类"可再生"的数据在 {@code SessionService} 里已经提前翻成 404 了，
     * 走到这里的是榜单、资料这类"删了会丢业务含义"的 key，只能报错让人来看。</p>
     */
    @ExceptionHandler(SerializationException.class)
    public ProblemDetail onUnreadableRedisValue(SerializationException error) {
        log.warn("Redis 中的值无法反序列化", error);
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                "Redis 中的值无法反序列化，通常是外部直接写入或旧版本格式；需要人工确认后清理该 key。原因: "
                        + error.getCause());
        detail.setTitle("数据无法解析");
        detail.setProperty("code", "DATA_UNREADABLE");
        return detail;
    }

    /**
     * 路径不存在。
     *
     * <p>WebFlux 的 {@link NoResourceFoundException} 只把路径塞进了消息
     * （{@code No static resource api/nope for request 'http://...'}），没有 getter，
     * 所以从消息里摘；摘不到就退到 {@code instance} 的路径，再退到不写路径。
     * 拼出来的路径补前导斜杠，和调用方看到的 URL 一致。</p>
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ProblemDetail onNoResource(NoResourceFoundException error) {
        String path = resourcePathOf(error.getMessage(), error.getBody().getInstance());
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND,
                path.isEmpty() ? "资源不存在" : "资源不存在：" + (path.startsWith("/") ? path : "/" + path));
        detail.setTitle("资源不存在");
        detail.setProperty("code", "NOT_FOUND");
        return detail;
    }

    @ExceptionHandler(MethodNotAllowedException.class)
    public ProblemDetail onMethodNotAllowed(MethodNotAllowedException error) {
        Set<HttpMethod> supported = error.getSupportedMethods();
        String methods = joinMethods(supported);
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.METHOD_NOT_ALLOWED,
                "请求方法不支持：" + error.getHttpMethod()
                        + (methods.isEmpty() ? "" : "，该路径支持：" + methods));
        detail.setTitle("请求方法不支持");
        detail.setProperty("code", "METHOD_NOT_ALLOWED");
        if (!methods.isEmpty()) {
            detail.setProperty("supportedMethods", methods);
        }
        return detail;
    }

    @ExceptionHandler(UnsupportedMediaTypeStatusException.class)
    public ProblemDetail onUnsupportedMediaType(UnsupportedMediaTypeStatusException error) {
        MediaType contentType = error.getContentType();
        String supported = joinMediaTypes(error.getSupportedMediaTypes());
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "不支持的请求内容类型：" + (contentType == null ? "未声明" : contentType.toString())
                        + (supported.isEmpty() ? "" : "，只接受：" + supported));
        detail.setTitle("请求内容类型不支持");
        detail.setProperty("code", "UNSUPPORTED_MEDIA_TYPE");
        if (contentType != null) {
            detail.setProperty("contentType", contentType.toString());
        }
        return detail;
    }

    @ExceptionHandler(NotAcceptableStatusException.class)
    public ProblemDetail onNotAcceptable(NotAcceptableStatusException error) {
        String supported = joinMediaTypes(error.getSupportedMediaTypes());
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_ACCEPTABLE,
                "无法按 Accept 指定的类型返回"
                        + (supported.isEmpty() ? "" : "，该接口只产出：" + supported));
        detail.setTitle("无法满足 Accept");
        detail.setProperty("code", "NOT_ACCEPTABLE");
        return detail;
    }

    /**
     * 请求体读不出来 / 参数类型对不上。
     *
     * <p>WebFlux 把这两件事都塞进 {@link ServerWebInputException}，detail 只有一句
     * {@code Failed to read HTTP message}，光看响应分不清"JSON 写错了"和"query 参数类型错了"。
     * 判据不是 {@code getMethodParameter()}（{@code @RequestBody} 参数也是方法参数，坏 JSON 时它同样非空），
     * 而是原因链里有没有类型信息：有 {@link TypeMismatchException} 或
     * {@link NumberFormatException} 才说明是"某个参数的值转不过去"，
     * 两者都没有才是请求体本身读不出来。</p>
     */
    @ExceptionHandler(ServerWebInputException.class)
    public ProblemDetail onUnreadable(ServerWebInputException error) {
        TypeMismatchException mismatch = findMismatch(error);
        String numberValue = numberValueOf(error);
        if (mismatch != null || numberValue != null) {
            MethodParameter parameter = error.getMethodParameter();
            String name = parameterNameOf(parameter, mismatch);
            Object rejected = mismatch == null ? numberValue : mismatch.getValue();
            Class<?> required = parameter != null ? parameter.getParameterType()
                    : mismatch == null ? Object.class : mismatch.getRequiredType();
            ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                    "参数 " + name + " 的取值不合法：" + rejected + "，需要 " + required.getSimpleName());
            detail.setTitle("请求参数不合法");
            detail.setProperty("code", "INVALID_ARGUMENT");
            detail.setProperty("parameter", name);
            detail.setProperty("rejectedValue", String.valueOf(rejected));
            return detail;
        }
        log.debug("请求体无法读取", error);
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "请求体不合法：无法按 Content-Type 解析，请检查 JSON 结构与字段类型");
        detail.setTitle("请求体不合法");
        detail.setProperty("code", "INVALID_BODY");
        return detail;
    }

    /**
     * 数字格式错。
     *
     * <p>{@code ?top=abc} 在 WebFlux 里可能直接以 {@link NumberFormatException} 抛到 advice，
     * 此时异常里只有 {@code For input string: "abc"}——参数名丢了，但至少不能把 Java 的原文
     * 当成给调用方看的文案。取值从消息里摘出来，参数名由 {@link #onUnreadable} 那条路径补。</p>
     */
    @ExceptionHandler(NumberFormatException.class)
    public ProblemDetail onNumberFormat(NumberFormatException error) {
        String rejected = numberValueOf(error);
        if (rejected == null) {
            rejected = "未知";
        }
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "参数取值不合法：" + rejected + "，需要整数");
        detail.setTitle("请求参数不合法");
        detail.setProperty("code", "INVALID_ARGUMENT");
        detail.setProperty("rejectedValue", rejected);
        return detail;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail onInvalidArgument(IllegalArgumentException error) {
        log.debug("请求参数不合法", error);
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, error.getMessage());
        detail.setTitle("请求参数不合法");
        detail.setProperty("code", "INVALID_ARGUMENT");
        return detail;
    }

    /**
     * Redis 拒绝了这条命令：最典型的是 {@code WRONGTYPE}——key 存在，但不是我们希望的类型
     * （会话该是 Hash、榜单该是 ZSet，实际是个 String）。
     *
     * <p>和 {@link #onUnreadableRedisValue} 是同一类问题：数据坏了，不是请求错了。
     * 改前这个异常一条分支都没有，直接落到 WebFlux 的默认错误体，回的是
     * {@code {"timestamp","path","status":500,"error":"Internal Server Error","trace":"…整条堆栈…",
     * "message":"WRONGTYPE Operation against a key holding the wrong kind of value"}}——
     * 与 README 里"没有 timestamp/path/error 这套默认体"的说法正好相反，
     * 而且把 Redis 原文和框架包名都回给了调用方。</p>
     */
    @ExceptionHandler(RedisCommandExecutionException.class)
    public ProblemDetail onRedisCommandRejected(RedisCommandExecutionException error) {
        log.warn("Redis 命令被拒绝，通常是 key 类型不对", error);
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                "Redis 中的数据无法按预期类型读取（需要人工确认后清理该 key）。原因: " + error.getMessage());
        detail.setTitle("数据无法解析");
        detail.setProperty("code", "DATA_UNREADABLE");
        return detail;
    }

    /**
     * 兜底：任何没被上面分支接住的异常都不能退回 WebFlux 的默认错误体。
     *
     * <p>没有这条分支时，默认错误体带着 {@code trace}（整条堆栈 + 包名）和 {@code message}
     * 回给调用方，与全模块的 problem+json 信封不是一套形状。这里只给一句固定文案，
     * 原始异常只进日志。
     */
    @ExceptionHandler(Exception.class)
    public ProblemDetail onUnexpected(Exception error) {
        log.error("未预期的服务端异常", error);
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                "服务内部错误，请稍后重试");
        detail.setTitle("服务内部错误");
        detail.setProperty("code", "INTERNAL_ERROR");
        return detail;
    }

    /** 从框架消息里摘出被请求的路径；摘不到就用 {@code instance}，再不行返回空串。 */
    static String resourcePathOf(String message, URI instance) {
        Matcher matcher = NO_STATIC_RESOURCE.matcher(message == null ? "" : message);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return instance == null || instance.getPath() == null ? "" : instance.getPath();
    }

    /** 原因链里的类型不匹配（{@code MethodArgumentTypeMismatchException} 是它的子类）。 */
    private static TypeMismatchException findMismatch(Throwable error) {
        Throwable cause = error;
        while (cause != null) {
            if (cause instanceof TypeMismatchException mismatch) {
                return mismatch;
            }
            if (cause.getCause() == cause) {
                return null;
            }
            cause = cause.getCause();
        }
        return null;
    }

    /** 没有类型不匹配异常时，从 {@code NumberFormatException} 的消息里把收到的值摘出来；没有就返回 {@code null}。 */
    private static String numberValueOf(Throwable error) {
        Throwable cause = error;
        while (cause != null) {
            if (cause instanceof NumberFormatException && cause.getMessage() != null) {
                return cause.getMessage().replaceAll("^For input string: \"?|\"?$", "");
            }
            if (cause.getCause() == cause) {
                return null;
            }
            cause = cause.getCause();
        }
        return null;
    }

    /**
     * 参数名。
     *
     * <p>{@code MethodParameter#getParameterName()} 依赖编译时的 {@code -parameters}；
     * 拿不到时退到类型不匹配异常里的名字（{@code ?top=abc} 那种它一定有），
     * 最后才写"未知参数"——总比在给调用方看的文案里写 {@code null} 强。</p>
     */
    static String parameterNameOf(MethodParameter parameter, TypeMismatchException mismatch) {
        if (parameter != null && parameter.getParameterName() != null) {
            return parameter.getParameterName();
        }
        if (mismatch instanceof MethodArgumentTypeMismatchException named && named.getName() != null) {
            return named.getName();
        }
        return "未知参数";
    }

    private static String joinMethods(Set<HttpMethod> methods) {
        return methods.stream().map(HttpMethod::name).sorted().collect(Collectors.joining(", "));
    }

    private static String joinMediaTypes(List<MediaType> types) {
        return types.stream().map(MediaType::toString).collect(Collectors.joining(", "));
    }
}