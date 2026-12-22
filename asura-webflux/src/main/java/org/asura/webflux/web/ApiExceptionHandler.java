package org.asura.webflux.web;

import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.asura.webflux.exception.RoomNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.core.MethodParameter;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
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
 * 统一错误体。
 *
 * <p>WebFlux 上 {@code @RestControllerAdvice} 的用法与 MVC 一模一样，
 * 返回 {@code ProblemDetail} 即可得到 RFC 9457 结构，不用自己拼错误 JSON。</p>
 *
 * <p><b>但框架自己的 4xx 是另一批类</b>，不逐个接住就会绕过这里、落到 Boot 的默认体
 * {@code {timestamp,path,status,error}}——同一个接口两种形状，{@code error} 还是英文：
 * 路径不存在是 {@link NoResourceFoundException}、方法不对是 {@link MethodNotAllowedException}、
 * 内容类型不对是 {@link UnsupportedMediaTypeStatusException}、Accept 协商失败是
 * {@link NotAcceptableStatusException}、参数/请求体读不出来是 {@link ServerWebInputException}。
 * MVC 那套 {@code ResponseEntityExceptionHandler} 的覆写方法在这里一个都对不上。</p>
 *
 * <p>{@code @Order(HIGHEST_PRECEDENCE)} 是必须的：容器里还有
 * {@code WebFluxResponseStatusExceptionHandler}，不表态归属就不确定。</p>
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /** 框架的路径不存在消息：{@code No static resource api/nope for request '...'}。 */
    private static final Pattern NO_STATIC_RESOURCE =
            Pattern.compile("No static resource (.+?) for request");

    @ExceptionHandler(RoomNotFoundException.class)
    public ProblemDetail onRoomNotFound(RoomNotFoundException error) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, error.getMessage());
        detail.setTitle("机房不存在");
        detail.setProperty("code", "ROOM_NOT_FOUND");
        return detail;
    }

    /**
     * 路径不存在。
     *
     * <p>WebFlux 的 {@link NoResourceFoundException} 只把路径塞进了消息，没有 getter，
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
        String methods = joinMethods(error.getSupportedMethods());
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
     * 参数/请求体读不出来（如 {@code ?max=abc}）。
     *
     * <p>WebFlux 把"参数值转不过去"和"坏 JSON"都塞进 {@link ServerWebInputException}，
     * detail 都是 {@code Failed to read HTTP message}。判据是原因链里有没有
     * {@link TypeMismatchException} 或 {@link NumberFormatException}：有才是"某个参数的值不对"，
     * 才谈得上告诉调用方是哪个参数；两者都没有就是请求体本身读不出来。</p>
     */
    @ExceptionHandler(ServerWebInputException.class)
    public ProblemDetail onUnreadableInput(ServerWebInputException error) {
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
     * <p>{@code ?max=abc} 在 WebFlux 里可能直接以 {@link NumberFormatException} 抛到 advice，
     * 此时异常里只有 {@code For input string: "abc"}——参数名丢了，但至少不能把 Java 原文
     * 当成给调用方看的文案。</p>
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
     * 拿不到时退到类型不匹配异常里的名字，最后才写"未知参数"。</p>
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