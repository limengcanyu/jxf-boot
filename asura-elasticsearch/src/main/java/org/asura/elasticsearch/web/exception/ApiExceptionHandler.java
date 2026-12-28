package org.asura.elasticsearch.web.exception;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.asura.elasticsearch.exception.ProductNotFoundException;
import org.asura.elasticsearch.exception.ProductSearchException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * RFC 9457（ProblemDetail）统一异常响应。
 *
 * <p>区分这些类：找不到 → 404，参数不合法 → 400，请求体读不懂 → 400，ES 执行失败 → 503，兜底 → 500，
 * 外加框架自己的 404/405/415/406。不要把 ES 的原始异常信息透给调用方：里面可能带集群地址、索引结构。
 *
 * <p><b>所有出口必须是同一个响应形状</b>：整改前 {@code @Valid} 失败和 JSON 解析失败走的是 Spring
 * 默认错误体 {@code {timestamp,status,error,path}}，同一个 400 有两种 JSON，而且不说哪个字段错了——
 * 前端只能弹"请求失败"，联调时得翻服务端日志才知道是 {@code price} 漏传。</p>
 *
 * <p>两个细节别省：①每个错误响应都显式写 {@code application/problem+json}，否则错误体自己还要过一次
 * 内容协商，{@code Accept: application/xml} 时 406 的 body 是空的；②{@code type} 显式写
 * {@code about:blank}，{@code forStatusAndDetail} 造出来的它默认是 null。</p>
 */
@RestControllerAdvice
// 必须排在 Boot 自带的 ProblemDetailsExceptionHandler 之前：它也是一个 @ControllerAdvice，
// 且把 MethodArgumentNotValidException / HttpMessageNotReadableException 都声明成了处理器。
// 不写 @Order 时我们的 advice 是 LOWEST_PRECEDENCE，后者的 "Invalid request content." 会先命中，
// 我们精心拼的字段级提示永远跑不到。
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ProductNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleNotFound(ProductNotFoundException e, HttpServletRequest request) {
        return respond(problem(HttpStatus.NOT_FOUND, "商品不存在", e.getMessage(), request));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> handleBadRequest(IllegalArgumentException e, HttpServletRequest request) {
        return respond(problem(HttpStatus.BAD_REQUEST, "搜索条件非法", e.getMessage(), request));
    }

    /**
     * 请求体校验失败：把"哪个字段、为什么"拼进 detail，并用 {@code errors} 给出可编程的映射。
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

        String detail = errors.entrySet().stream()
                .map(entry -> entry.getKey() + ": " + entry.getValue())
                .collect(Collectors.joining("；"));
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "参数校验失败",
                detail.isBlank() ? "请求参数不合法" : detail, request);
        problem.setProperty("errors", errors);
        return respond(problem);
    }

    /**
     * 请求体读不懂：JSON 语法错、字段类型不匹配、枚举值拼错都落这里。
     *
     * <p>根因是可读的业务提示时（例如 {@code sort} 的 {@code @JsonCreator} 抛的
     * {@code IllegalArgumentException}）直接透出；否则只给一句"检查字段类型"，不外漏 Jackson 的栈信息。</p>
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleUnreadable(HttpMessageNotReadableException e,
                                                          HttpServletRequest request) {
        ProblemDetail detail = problem(HttpStatus.BAD_REQUEST, "请求体无法解析", readableReason(e), request);
        String unknownField = unknownFieldOf(e);
        if (unknownField != null) {
            // Jackson 原文是 `Unrecognized field "id" (class ...IndexProductRequest), not marked as ignorable`：
            // 带全类名，还会被当成"字段类型不一致"讲。换成人话，并把字段名单独平铺出去。
            detail.setDetail("请求体包含未知字段：" + unknownField + "，请检查字段拼写");
            detail.setProperty("field", unknownField);
        }
        return respond(detail);
    }

    @ExceptionHandler(ProductSearchException.class)
    public ResponseEntity<ProblemDetail> handleSearchFailure(ProductSearchException e, HttpServletRequest request) {
        return respond(problem(HttpStatus.SERVICE_UNAVAILABLE, "搜索失败",
                "搜索服务暂时不可用，请稍后重试", request));
    }

    /** 路径不存在。Spring 6.1+ 由静态资源处理器抛，默认 detail 是 "No static resource api/nope."，别照抄给客户端。 */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ProblemDetail> handleNoResource(NoResourceFoundException e, HttpServletRequest request) {
        return respond(problem(HttpStatus.NOT_FOUND, titleOf(HttpStatus.NOT_FOUND),
                "接口不存在：" + request.getMethod() + " " + request.getRequestURI(), request));
    }

    /** 关掉静态资源映射后走这条，效果同上。 */
    @ExceptionHandler(NoHandlerFoundException.class)
    public ResponseEntity<ProblemDetail> handleNoHandler(NoHandlerFoundException e, HttpServletRequest request) {
        return respond(problem(HttpStatus.NOT_FOUND, titleOf(HttpStatus.NOT_FOUND),
                "接口不存在：" + e.getHttpMethod() + " " + e.getRequestURL(), request));
    }

    /** 路径对、方法不对：要把"这个接口支持哪些方法"告诉客户端。 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleMethodNotSupported(HttpRequestMethodNotSupportedException e,
                                                                  HttpServletRequest request) {
        List<String> supported = supportedMethods(e);
        ProblemDetail problem = problem(HttpStatus.METHOD_NOT_ALLOWED, titleOf(HttpStatus.METHOD_NOT_ALLOWED),
                supported.isEmpty()
                        ? "该接口不支持 " + e.getMethod() + " 方法"
                        : "该接口只支持 " + String.join("/", supported) + "，收到 " + e.getMethod(),
                request);
        problem.setProperty("supported", supported);
        return respond(problem);
    }

    /** Content-Type 不对：说清只收什么。 */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e,
                                                                     HttpServletRequest request) {
        List<String> supported = e.getSupportedMediaTypes().stream().map(MediaType::toString).toList();
        MediaType received = e.getContentType();
        ProblemDetail problem = problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                titleOf(HttpStatus.UNSUPPORTED_MEDIA_TYPE),
                "请求体只接受 " + String.join("/", supported) + "，收到 "
                        + (received == null ? "未知类型" : received.toString()),
                request);
        problem.setProperty("supported", supported);
        return respond(problem);
    }

    /**
     * 客户端 Accept 要的格式产不出来。改造前这条根本没有处理器，落到兜底的 500/空 body 上——
     * 错误响应自己也要过内容协商，协商失败就写不出东西。
     */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<ProblemDetail> handleNotAcceptable(HttpMediaTypeNotAcceptableException e,
                                                             HttpServletRequest request) {
        List<String> producible = e.getSupportedMediaTypes().stream().map(MediaType::toString).toList();
        ProblemDetail problem = problem(HttpStatus.NOT_ACCEPTABLE, titleOf(HttpStatus.NOT_ACCEPTABLE),
                "Accept 指定的类型无法产出，本接口只能产出 " + String.join("/", producible), request);
        problem.setProperty("producible", producible);
        return respond(problem);
    }

    /**
     * 兜底。
     *
     * <p>用 {@code RuntimeException} 而不是 {@code Exception}：Spring 自己的 404
     * （{@code NoResourceFoundException}）、405（{@code HttpRequestMethodNotSupportedException}）
     * 继承的是 {@code ServletException}，收进来会把"路径写错"变成 500。
     * 已经带 {@link ErrorResponse} 的异常（{@code ResponseStatusException} 等）保留它自己的状态码，
     * 但标题若是框架默认的英文 reason phrase 就换成中文。</p>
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
        log.error("未处理的运行时异常", e);
        return respond(problem(HttpStatus.INTERNAL_SERVER_ERROR, "服务内部错误", "请稍后重试", request));
    }

    /** 造信封：中文标题、显式 type、instance 指回请求路径。 */
    private static ProblemDetail problem(HttpStatus status, String title, String detail, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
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
     * 否则 {@code Accept: application/xml} 打 404/405/406 会得到空 body（协商失败没东西可写）。</p>
     */
    private static ResponseEntity<ProblemDetail> respond(ProblemDetail problem) {
        return ResponseEntity.status(problem.getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    /** 框架给的是 {@code Set<HttpMethod>}，按名字排序，保证 detail 文案稳定。 */
    private static List<String> supportedMethods(HttpRequestMethodNotSupportedException e) {
        if (e.getSupportedHttpMethods() == null) {
            return List.of();
        }
        return e.getSupportedHttpMethods().stream().map(HttpMethod::name).sorted().toList();
    }

    /** 状态码 → 中文标题，只用于框架自己抛的那些；业务错各自有更具体的标题。 */
    private static String titleOf(HttpStatus status) {
        return switch (status.value()) {
            case 400 -> "请求有误";
            case 404 -> "资源不存在";
            case 405 -> "请求方法不支持";
            case 406 -> "无法产出客户端要求的格式";
            case 409 -> "资源已存在";
            case 415 -> "请求体类型不支持";
            case 500 -> "服务器内部错误";
            case 503 -> "服务不可用";
            default -> status.getReasonPhrase();
        };
    }

    /**
     * 从异常链里找出「未知字段」的名字，找不到返回 {@code null}。
     *
     * <p>Jackson 2 把这个异常放在 {@code com.fasterxml.jackson.databind.exc}，Jackson 3 放在
     * {@code tools.jackson.databind.exc}——同名同义但类型不兼容，硬 import 一个就把模块钉死在某条升级路径上。
     */
    private static String unknownFieldOf(Throwable throwable) {
        for (Throwable cursor = throwable; cursor != null; ) {
            if ("UnrecognizedPropertyException".equals(cursor.getClass().getSimpleName())) {
                try {
                    Object name = cursor.getClass().getMethod("getPropertyName").invoke(cursor);
                    return name instanceof String field && !field.isBlank() ? field : null;
                } catch (Exception ignored) {
                    // 方法不存在、不可访问、或目标方法自己抛了异常：都只是"取不到名字"，退回通用文案
                    return null;
                }
            }
            Throwable next = cursor.getCause();
            cursor = next == cursor ? null : next;
        }
        return null;
    }

    /**
     * 取 Jackson 的原始消息（{@code getOriginalMessage()}），取不到或类型不是 Jackson 异常时返回 {@code null}。
     *
     * <p>这里**不能**写 {@code instanceof JsonMappingException}：HTTP 层跑的是 Jackson 3，
     * 解析失败抛的是 {@code tools.jackson.databind.exc.MismatchedInputException}，与 Jackson 2 的
     * {@code com.fasterxml.jackson.databind.JsonMappingException} 同名同义但类型不兼容——那个 {@code instanceof}
     * 永远是 false，整段退化成一句通用兜底，Jackson 说的"收到的值是什么、期望什么类型"全丢了
     * （4.6.182 实锤：{@code "price":"abc"} 只回「字段类型不匹配」，不提 abc）。
     * 两个版本的异常都有 {@code getOriginalMessage()}，所以按类名认、反射调用，和 {@link #unknownFieldOf} 同一套路。
     */
    private static String originalJacksonMessage(Throwable cause) {
        // 走到 Object.class 必然结束（getSuperclass() 链以 Object 为终点），所以不必再判 type != null：
        // 那个条件永远为真，留着只是一条测不掉的假分支
        for (Class<?> type = cause.getClass(); type != Object.class; type = type.getSuperclass()) {
            String name = type.getSimpleName();
            if (!"JsonMappingException".equals(name) && !"DatabindException".equals(name)) {
                continue;
            }
            try {
                Object message = type.getMethod("getOriginalMessage").invoke(cause);
                return message instanceof String text && !text.isBlank() ? text : null;
            } catch (Exception ignored) {
                // 方法不可访问或目标方法自己抛了：只是"取不到原话"，退回通用文案
                return null;
            }
        }
        return null;
    }

    private static String readableReason(HttpMessageNotReadableException e) {
        for (Throwable cause = e; cause != null; ) {
            if (cause instanceof IllegalArgumentException && cause.getMessage() != null) {
                return cause.getMessage();
            }
            String original = originalJacksonMessage(cause);
            if (original != null) {
                // Jackson 的原始信息里常带 "through reference chain"，对调用方没有意义，只保留第一句
                int cut = original.indexOf(" at [Source");
                return cut > 0 ? original.substring(0, cut) : original;
            }
            // 防御自引用的 cause 链（getCause() 返回 this）：照原样走下去会死循环，请求永远不返回
            Throwable next = cause.getCause();
            cause = next == cause ? null : next;
        }
        return "请求体不是合法 JSON，或字段类型不匹配（name、category、price、stock 必填）";
    }
}