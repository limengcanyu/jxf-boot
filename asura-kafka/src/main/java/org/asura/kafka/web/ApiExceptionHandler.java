package org.asura.kafka.web;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.asura.kafka.exception.OrderEventPublishException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 统一异常输出，格式遵循 RFC 9457（{@link ProblemDetail}）。
 *
 * <p>出口按"调用方该怎么办"分六类：503 表示消息没进 Kafka、可以重试；400 表示请求本身有问题
 * （字段校验失败 / 请求体读不出来 / 参数类型不对），改请求再发；404、405、415、406 表示路径、方法、
 * Content-Type 或 Accept 写错；只有 500 才是服务自己出错。</p>
 *
 * <p>三条踩过的坑：①不能只有一个 {@code @ExceptionHandler(Exception.class)} 兜底，那会把空 body、坏 JSON、
 * 字段类型不对、路径写错统统抬成 500；②{@code @RestControllerAdvice} 不写 {@code @Order} 时优先级最低，
 * Boot 自带的 {@code ProblemDetailsExceptionHandler} 会先把这些异常接走，字段级提示一条都跑不到；
 * ③<b>没显式接住的 4xx 会落到容器 {@code /error}</b>，回来的既不是 problem+json 也不是中文，
 * 本机（devtools 在 runtime classpath，它把 {@code server.error.include-stacktrace} 设成 always）
 * 连整条堆栈都吐给客户端。</p>
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class ApiExceptionHandler {

    /** 消息没写进去：对调用方是"暂时不可用"，可以重试。 */
    @ExceptionHandler(OrderEventPublishException.class)
    public ResponseEntity<ProblemDetail> handlePublishFailure(OrderEventPublishException e,
                                                              HttpServletRequest request) {
        log.error("订单事件投递失败", e);
        return respond(problem(HttpStatus.SERVICE_UNAVAILABLE, "消息投递失败", e.getMessage(), request));
    }

    /**
     * 字段校验失败：detail 说第一个错，errors 把每个字段的原因都带上，调用方不必试错。
     *
     * <p>字段按名字排序，保证同一份错误每次的文案一致（前端展示和断言都依赖这个稳定性）。</p>
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleValidation(MethodArgumentNotValidException e,
                                                          HttpServletRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors().stream()
                .sorted(Comparator.comparing(FieldError::getField))
                .forEach(error -> errors.putIfAbsent(
                        error.getField(),
                        error.getDefaultMessage() == null ? "不合法" : error.getDefaultMessage()));

        String detail = errors.isEmpty()
                // 只有全局错误（对象级 reject）时没有字段名可拼，退回到全局错误的消息
                ? e.getBindingResult().getGlobalErrors().stream()
                        .map(org.springframework.validation.ObjectError::getDefaultMessage)
                        .filter(Objects::nonNull)
                        .findFirst()
                        .orElse("请求参数不合法")
                : errors.entrySet().stream()
                        .map(entry -> entry.getKey() + " " + entry.getValue())
                        .findFirst()
                        .orElse("请求参数不合法");

        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "参数校验失败", detail, request);
        if (!errors.isEmpty()) {
            problem.setProperty("errors", errors);
        }
        return respond(problem);
    }

    /**
     * 请求体读不出来：空 body、坏 JSON、字段类型不对（例如 {@code quantity="abc"}）。
     *
     * <p>不接的话框架会把 "Required request body is missing: public org.asura.kafka.domain.OrderEvent
     * org.asura.kafka.web.OrderEventController.publish(...)" 原样回给客户端——内部类名和签名都漏出去了。
     */
    /**
     * 请求体读不出来。
     *
     * <p>字段拼错（{@code "itemNam"}）与类型不匹配（{@code "quantity":"abc"}）是两种错：
     * 前者 Jackson 只在 message 里写一句 {@code Unrecognized field "itemNam"}，前端没法据此标红输入框，
     * 所以单独把字段名提出来放进 {@code field}，detail 也换成中文。</p>
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleUnreadableBody(HttpMessageNotReadableException e,
                                                              HttpServletRequest request) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "请求体无法解析", readableReason(e), request);
        String unknownField = unknownFieldOf(e);
        if (unknownField != null) {
            problem.setDetail("请求体包含未知字段：" + unknownField + "，请检查字段拼写");
            problem.setProperty("field", unknownField);
        }
        return respond(problem);
    }

    /**
     * 从 cause 链上找出"未识别字段"的字段名。
     *
     * <p>按类名找而不是硬 import：Jackson 2 的 {@code UnrecognizedPropertyException} 在
     * {@code com.fasterxml.jackson.databind.exc}、Jackson 3 的在 {@code tools.jackson.databind.exc}，
     * 两者同名同义但类型不兼容，硬绑一个就把模块钉死在某条升级路径上。
     * 字段名用反射取 {@code getPropertyName()}（两个版本的方法名一致）。</p>
     */
    private static String unknownFieldOf(Throwable e) {
        for (Throwable cursor = e; cursor != null && cursor != cursor.getCause(); cursor = cursor.getCause()) {
            if (!"UnrecognizedPropertyException".equals(cursor.getClass().getSimpleName())) {
                continue;
            }
            try {
                return String.valueOf(cursor.getClass().getMethod("getPropertyName").invoke(cursor));
            } catch (ReflectiveOperationException ignored) {
                // 取不到字段名就退回 readableReason 的通用文案，不因为这点小事 500
                return null;
            }
        }
        return null;
    }

    /** {@code ?page=abc} 这类：参数名和原值都要回给调用方，否则它只能猜是哪个参数错了。 */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ProblemDetail> handleTypeMismatch(MethodArgumentTypeMismatchException e,
                                                            HttpServletRequest request) {
        return respond(problem(HttpStatus.BAD_REQUEST, "参数类型不匹配",
                "参数 " + e.getName() + " 的值 " + e.getValue() + " 无法转换为需要的类型", request));
    }

    /** 必填参数没给：把参数名说清楚。 */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ProblemDetail> handleMissingParameter(MissingServletRequestParameterException e,
                                                                HttpServletRequest request) {
        return respond(problem(HttpStatus.BAD_REQUEST, "缺少必需参数",
                "缺少必需参数 " + e.getParameterName() + "（" + e.getParameterType() + "）", request));
    }

    /** 路径写错：这是 404，不是服务故障。detail 用资源路径指回去，别只回 {@code api/nope} 这种半截字符串。 */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ProblemDetail> handleNotFound(NoResourceFoundException e, HttpServletRequest request) {
        return respond(problem(HttpStatus.NOT_FOUND, "接口不存在",
                "接口不存在：" + request.getMethod() + " " + request.getRequestURI(), request));
    }

    /** 关掉静态资源映射后走这条，效果同上。 */
    @ExceptionHandler(NoHandlerFoundException.class)
    public ResponseEntity<ProblemDetail> handleNoHandler(NoHandlerFoundException e, HttpServletRequest request) {
        return respond(problem(HttpStatus.NOT_FOUND, "接口不存在",
                "接口不存在：" + e.getHttpMethod() + " " + e.getRequestURL(), request));
    }

    /** 方法不支持：顺带告诉调用方哪些方法可用，省一次猜测。 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleMethodNotSupported(HttpRequestMethodNotSupportedException e,
                                                                  HttpServletRequest request) {
        List<String> supported = e.getSupportedHttpMethods() == null
                ? List.of()
                : e.getSupportedHttpMethods().stream().map(HttpMethod::name).sorted().toList();
        ProblemDetail problem = problem(HttpStatus.METHOD_NOT_ALLOWED, "请求方法不支持",
                supported.isEmpty()
                        ? "该接口不支持 " + e.getMethod() + " 方法"
                        : "该接口只支持 " + String.join("/", supported) + "，收到 " + e.getMethod(),
                request);
        problem.setProperty("supported", supported);
        return respond(problem);
    }

    /**
     * Content-Type 不对：说清只收什么。
     *
     * <p>这条以前没有处理器，请求会落到容器 {@code /error}：body 变成
     * {@code {timestamp,status,error,trace,message,path}}，与其它错误两套形状；devtools 又把
     * {@code server.error.include-stacktrace} 设成 always，于是整条堆栈（含内部类名）直接回给客户端。</p>
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e,
                                                                     HttpServletRequest request) {
        List<String> supported = e.getSupportedMediaTypes().stream().map(MediaType::toString).toList();
        MediaType received = e.getContentType();
        ProblemDetail problem = problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "请求体类型不支持",
                "请求体只接受 " + String.join("/", supported) + "，收到 "
                        + (received == null ? "未知类型" : received.toString()),
                request);
        problem.setProperty("supported", supported);
        return respond(problem);
    }

    /** 客户端 Accept 要的格式产不出来：说清只能产出什么，别回一个空 body。 */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<ProblemDetail> handleNotAcceptable(HttpMediaTypeNotAcceptableException e,
                                                             HttpServletRequest request) {
        List<String> producible = e.getSupportedMediaTypes().stream().map(MediaType::toString).toList();
        ProblemDetail problem = problem(HttpStatus.NOT_ACCEPTABLE, "无法产出客户端要求的格式",
                "Accept 指定的类型无法产出，本接口只能产出 " + String.join("/", producible), request);
        problem.setProperty("producible", producible);
        return respond(problem);
    }

    /**
     * 兜底：只接 {@link RuntimeException}。
     *
     * <p>接 {@code Exception} 会把 Spring 的 404/405（继承 {@code ServletException}）也吞进来；
     * 已经是 {@link ErrorResponse} 的异常（例如 {@code ResponseStatusException}）保留它自己的状态码与响应体，
     * 但标题若是框架默认的英文 reason phrase 就换中文。</p>
     */
    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(RuntimeException e, HttpServletRequest request) {
        if (e instanceof ErrorResponse errorResponse) {
            ProblemDetail body = errorResponse.getBody();
            HttpStatus status = HttpStatus.resolve(body.getStatus());
            if (status != null && Objects.equals(body.getTitle(), status.getReasonPhrase())) {
                body.setTitle(titleOf(status));
            }
            return respond(body);
        }
        log.error("未预期的异常", e);
        return respond(problem(HttpStatus.INTERNAL_SERVER_ERROR, "服务器内部错误", "请稍后重试", request));
    }

    /** 造信封：中文标题、显式 type、instance 指回请求路径。 */
    private static ProblemDetail problem(HttpStatus status, String title, String detail,
                                         HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        // forStatusAndDetail 造出来的 type 默认是 null，客户端拿不到可机读的类型
        problem.setType(URI.create("about:blank"));
        problem.setTitle(title);
        if (request != null) {
            problem.setInstance(URI.create(request.getRequestURI()));
        }
        return problem;
    }

    /**
     * 错误响应一律写死 {@code application/problem+json}。
     *
     * <p>{@code ResponseEntity} 上给了具体 Content-Type 后 Spring 就不再按 {@code Accept} 选转换器，
     * 否则 {@code Accept: application/xml} 打 4xx 会得到空 body（协商失败没东西可写）。
     */
    private static ResponseEntity<ProblemDetail> respond(ProblemDetail problem) {
        return ResponseEntity.status(problem.getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    /**
     * 请求体读不懂时说人话。
     *
     * <p>三类要分开：①压根没 body（框架原话 {@code Required request body is missing: public ...}）；
     * ②JSON 语法错（{@code Unexpected character 'b' (code 98)}）；③字段类型错
     * （{@code Cannot deserialize value of type `int` from String "abc"}，能指出字段，保留）。
     * 三种都砍掉 {@code at [Source: ...]} 尾巴——那是给写代码的人看的，不是给调用方看的。
     */
    private static String readableReason(HttpMessageNotReadableException e) {
        Throwable cursor = e;
        while (cursor.getCause() != null && cursor.getCause() != cursor) {
            cursor = cursor.getCause();
        }
        String message = cursor.getMessage() == null ? "" : cursor.getMessage();
        String firstLine = message.lines().findFirst().orElse(message);
        int sourceAt = firstLine.indexOf(" at [Source");
        if (sourceAt > 0) {
            firstLine = firstLine.substring(0, sourceAt);
        }
        if (firstLine.startsWith("Required request body is missing")) {
            return "缺少请求体：该接口需要 JSON 请求体";
        }
        if (firstLine.contains("Unexpected character") || firstLine.contains("Unexpected end-of-input")) {
            return "请求体不是合法 JSON，请检查引号、括号与逗号";
        }
        if (firstLine.isBlank()) {
            return "请求体不是合法 JSON，或字段类型与接口定义不一致";
        }
        return "请求体字段类型与接口定义不一致：" + firstLine;
    }

    /** 状态码 → 中文标题，只用于框架自己抛的那些；业务错各自有更具体的标题。 */
    private static final Map<Integer, String> TITLES = Map.of(
            400, "请求有误",
            404, "资源不存在",
            405, "请求方法不支持",
            406, "无法产出客户端要求的格式",
            409, "资源状态冲突",
            415, "请求体类型不支持",
            500, "服务器内部错误",
            503, "服务不可用");

    private static String titleOf(HttpStatus status) {
        return TITLES.getOrDefault(status.value(), status.getReasonPhrase());
    }
}