package org.asura.basic.validation;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.asura.basic.dto.ApiResult;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 校验失败与请求错误的统一出口。
 *
 * <p>整改前三个 {@code @ExceptionHandler} 都返回 {@code String}：HTTP 状态码恒为 200，
 * body 是纯文本 {@code 名称不能为空；年龄不能为空}。调用方只能靠字符串判断成败，
 * 和仓库其他模块的 {@code {"code","msg"}} 也不一致。现在统一成 {@link ApiResult}，
 * 并让 body 里的 {@code code} 与 HTTP 状态码成对出现。
 *
 * <p>{@code @Order(HIGHEST_PRECEDENCE)} 是必须的：兜底那条接的是 {@code Exception}，
 * 只要它比 Boot 自带的 problemdetails 处理器先生效，框架异常就会全部落到兜底里变成 500。
 * 405（方法不支持）与 415（Content-Type 不支持）就是这个位置漏的两条——改前分别表现为
 * {@code GET /validation/validate} 和"不带 Content-Type 发 JSON"都回 500"服务器内部错误"。
 * 反过来的一端是 406：{@code Accept: application/xml} 时框架连错误体都写不出来，
 * 只能回一个空响应，所以那条单独用字节数组返回。
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class WebValidationExceptionHandler {

    /**
     * Jackson 拒绝"小数塞进整型字段"时的措辞，形如
     * {@code Cannot coerce Floating-point value (-0.5) to `int` value}。
     *
     * <p>按措辞而不是异常类型判断：Jackson 2 与 3 的包名不同，措辞一致。
     */
    private static final Pattern FLOATING_VALUE =
            Pattern.compile("Floating-point value \\((-?\\d+(?:\\.\\d+)?(?:[eE][-+]?\\d+)?)\\)");

    /** 引用链的最后一段：{@code ... Person["age"]} */
    private static final Pattern LAST_FIELD = Pattern.compile("\\[\"([^\"]+)\"\\]");

    /**
     * 406 的响应体，预先序列化。
     *
     * <p>这个位置不能交给 Jackson：正因为没有任何可用的消息转换器，才会走到 406。
     */
    private static final byte[] NOT_ACCEPTABLE_BODY =
            "{\"code\":406,\"msg\":\"只支持 JSON 响应，请把 Accept 头改为 application/json\",\"data\":null}"
                    .getBytes(StandardCharsets.UTF_8);

    /** {@code @Valid @RequestBody} 校验失败 */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResult<Void>> handleMethodArgumentNotValid(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getAllErrors().stream()
                .map(ObjectError::getDefaultMessage)
                .collect(Collectors.joining("；"));
        return ResponseEntity.badRequest().body(ApiResult.fail(400, message));
    }

    /** 表单/查询参数绑定到对象后校验失败 */
    @ExceptionHandler(BindException.class)
    public ResponseEntity<ApiResult<Void>> handleBind(BindException e) {
        String message = e.getBindingResult().getAllErrors().stream()
                .map(ObjectError::getDefaultMessage)
                .collect(Collectors.joining("；"));
        return ResponseEntity.badRequest().body(ApiResult.fail(400, message));
    }

    /** 方法参数上的约束（{@code @RequestParam @Min(1)} 这类）校验失败 */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResult<Void>> handleConstraintViolation(ConstraintViolationException e) {
        String message = e.getConstraintViolations().stream()
                .map(ConstraintViolation::getMessage)
                .collect(Collectors.joining("；"));
        return ResponseEntity.badRequest().body(ApiResult.fail(400, message));
    }

    /**
     * Controller 方法参数上的约束（{@code @RequestParam @NotBlank} 这类）校验失败。
     *
     * <p>Spring Framework 6.1 起，controller 参数上的约束由框架内置校验处理，抛出的是
     * {@link HandlerMethodValidationException}（{@code ResponseStatusException} 的子类），
     * 而不是 {@link ConstraintViolationException}——后者只在类上加了 {@code @Validated}、
     * 走 AOP 方法校验时才会出现。两个都接：同一份约束，两种接入方式给出的必须是同一种响应。
     *
     * <p>不接的后果很具体：{@code @NotBlank} 把空串挡住了，但异常落到兜底处理器，
     * 客户端拿到 500"服务器内部错误"——对着一次参数写错的请求去查服务端故障。
     */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiResult<Void>> handleHandlerMethodValidation(HandlerMethodValidationException e) {
        String message = e.getAllErrors().stream()
                .map(MessageSourceResolvable::getDefaultMessage)
                .collect(Collectors.joining("；"));
        return ResponseEntity.badRequest().body(ApiResult.fail(400, message));
    }

    /**
     * body 不是合法 JSON、或字段类型对不上。
     *
     * <p>{@code Person.age} 有 {@code @Min(0)/@Max(200)}，但约束跑在反序列化之后：
     * Jackson 默认 {@code ACCEPT_FLOAT_AS_INT=true}，{@code -0.5} 会被截成 0、
     * {@code 200.9} 截成 200，两个非法值都能通过校验。关掉之后这里接到异常，
     * 但原来统一回"请求体格式不正确，需要合法的 JSON"——JSON 完全正确，
     * 客户端只会去数括号。现在点名到字段。
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResult<Void>> handleNotReadable(HttpMessageNotReadableException e) {
        // 异常消息里有原始报文的片段和 Jackson 的类名，只进日志，不给调用方看
        String reason = readableReason(e);
        log.warn("请求体无法解析：{}", reason);

        Matcher floating = FLOATING_VALUE.matcher(reason);
        if (floating.find()) {
            return ResponseEntity.badRequest().body(ApiResult.fail(400,
                    "字段 " + lastFieldOf(reason) + " 只能是整数，收到小数 " + floating.group(1)));
        }
        return ResponseEntity.badRequest().body(ApiResult.fail(400, "请求体格式不正确，需要合法的 JSON"));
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

    /**
     * 缺少必填的请求参数，例如 {@code /aop/compute} 只传了 {@code tenantId}。
     * <p>
     * 这类异常不显式接住会落到下面的 {@code Exception} 兜底，变成 500"服务器内部错误"，
     * 调用方会当服务故障去重试和告警 —— 实际只是请求写错了。
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResult<Void>> handleMissingParameter(MissingServletRequestParameterException e) {
        return ResponseEntity.badRequest()
                .body(ApiResult.fail(400, "缺少必填参数：" + e.getParameterName()));
    }

    /** 参数类型对不上，例如 {@code ?page=abc} 要求 int */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResult<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        return ResponseEntity.badRequest()
                .body(ApiResult.fail(400, "参数格式不正确：" + e.getName()));
    }

    /** 路径不存在。不单独接住会被兜底处理器吞成 500 */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResult<Void>> handleNotFound(NoResourceFoundException e) {
        // getResourcePath() 不带前导斜杠，直接拼会得到"接口不存在：nope"
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiResult.fail(404, "接口不存在：/" + e.getResourcePath()));
    }

    /**
     * 方法不支持，例如 {@code GET /validation/validate}。
     *
     * <p>不显式接就是兜底的 500：调用方会当成服务故障去重试、告警，实际只是方法写错。
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResult<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(ApiResult.fail(405, "不支持 " + e.getMethod() + "，该路径支持：" + e.getSupportedHttpMethods()));
    }

    /**
     * Content-Type 不支持，例如不带 {@code application/json} 直接发 JSON 体。
     *
     * <p>同样是"请求写错了"，应该是 415，落到兜底里就变成了"服务器内部错误"。
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResult<Void>> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                .body(ApiResult.fail(415, "不支持的 Content-Type：" + e.getContentType() + "，请用 application/json"));
    }

    /**
     * Accept 头里没有任何服务端能产出的格式，例如 {@code Accept: application/xml}。
     *
     * <p>这条不能返回 {@code ResponseEntity<ApiResult>}：协商失败正是"写不出 JSON"这件事本身，
     * 再让 Spring 按 Accept 选一次转换器，结果还是 406，而且
     * {@code Content-Length: 0} —— 调用方拿到一个连状态码含义都没写的空响应。
     *
     * <p>所以 body 预渲染成 {@code byte[]}，并显式给出 {@code Content-Type: application/json}：
     * 响应头里已经有具体媒体类型时，Spring 直接拿它选转换器，不再走 Accept 协商。
     */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<byte[]> handleNotAcceptable(HttpMediaTypeNotAcceptableException e) {
        return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE)
                .contentType(MediaType.APPLICATION_JSON)
                .body(NOT_ACCEPTABLE_BODY);
    }

    /** 兜底：只回固定文案，堆栈留日志 */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResult<Void>> handleOthers(Exception e) {
        log.error("请求处理失败", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResult.fail(500, "服务器内部错误"));
    }
}
