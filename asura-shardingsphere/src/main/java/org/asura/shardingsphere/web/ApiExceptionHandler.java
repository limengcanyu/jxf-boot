package org.asura.shardingsphere.web;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import jakarta.servlet.http.HttpServletRequest;

import org.asura.shardingsphere.exception.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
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
 * 统一错误出口（RFC 9457 {@link ProblemDetail}）。
 *
 * <p>出口按"调用方要改什么"分档：缺参数 / 类型不对 / 请求体读不出来 / 校验失败 / 超范围 / 分片键没有落点 → 400，
 * 路径不存在 → 404，方法不对 → 405，{@code Accept} 满足不了 → 406，{@code Content-Type} 不对 → 415，
 * 单号或状态冲突 → 409，只有真正没料到的运行时异常才是 500。</p>
 *
 * <p>四条踩过的坑：①只接 {@code Exception} 会吞掉 Spring 的 404/405（它们是 {@code ServletException} 子类），
 * 于是"改 URL 就能成功"的请求被报成 500；②不写 {@code @Order} 时 advice 是 {@code LOWEST_PRECEDENCE}，
 * Boot 自带的 {@code ProblemDetailsExceptionHandler} 先接走框架异常；③直接返回 {@code ProblemDetail}
 * 而不写死 Content-Type 时，错误响应自己也要走内容协商——{@code Accept: application/xml} 会拿到空 body；
 * ④<b>没接住的 415 落容器 {@code /error}</b>：body 变成 {@code {timestamp,status,error,trace,...}} 并带整条堆栈
 * （devtools 在 runtime classpath 时它会把 {@code include-stacktrace} 设成 always）。
 * 业务异常的标题也不能用 {@code getStatus().getReasonPhrase()}：同一接口 400 是中文、404 是 {@code "Not Found"}，
 * 客户端没法按 title 展示。</p>
 *
 * <p>分片特有的两条：<b>分片键越界不是服务故障</b>（分库 profile 下 {@code userId=-1} 会被拼成 {@code ds_-1}，
 * ShardingSphere 报 {@code No sharding database route info}，Spring 翻成 {@code DataIntegrityViolationException}）；
 * <b>数值超范围同理</b>（{@code amount} 超出 {@code DECIMAL(12,2)} 时 MySQL 报 {@code Out of range value}）。
 * 两者都是调用方自己就能改的输入。</p>
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ProblemDetail> handleApiException(ApiException e, HttpServletRequest request) {
        HttpStatus status = e.getStatus();
        return respond(problem(status, titleOf(status), e.getMessage(), request));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> handleIllegalArgument(IllegalArgumentException e,
                                                               HttpServletRequest request) {
        return respond(problem(HttpStatus.BAD_REQUEST, "请求参数不合法", e.getMessage(), request));
    }

    /**
     * 唯一键冲突 → 409；分片路由失败 / 数值越界 → 400。
     *
     * <p>三条原来全部归 500：{@code DuplicateKeyException} 是"换个单号再发"，
     * {@code No sharding database route info} 是"分片键传错了"，{@code Out of range value} 是"金额超列范围"。</p>
     */
    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<ProblemDetail> handleDuplicateKey(DuplicateKeyException e, HttpServletRequest request) {
        return respond(problem(HttpStatus.CONFLICT, "数据已存在", "数据已存在，请换一个业务编号再试", request));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetail> handleIntegrity(DataIntegrityViolationException e,
                                                         HttpServletRequest request) {
        String message = rootMessage(e);
        if (message.contains("No sharding database route info")
                || message.contains("No sharding table route info")) {
            return respond(problem(HttpStatus.BAD_REQUEST, "分片键没有落点",
                    "分片键必须为正整数：当前取值没有任何物理库表可以路由", request));
        }
        if (message.contains("Out of range value") || message.contains("Data truncation")) {
            return respond(problem(HttpStatus.BAD_REQUEST, "数值超出范围",
                    "数值超出列的取值范围，请检查金额等数值字段", request));
        }
        log.warn("数据完整性校验失败", e);
        return respond(problem(HttpStatus.BAD_REQUEST, "数据不满足约束",
                message.isBlank() ? "数据不满足约束" : message, request));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ProblemDetail> handleTypeMismatch(MethodArgumentTypeMismatchException e,
                                                           HttpServletRequest request) {
        String expected = e.getRequiredType() == null ? "未知类型" : e.getRequiredType().getSimpleName();
        return respond(problem(HttpStatus.BAD_REQUEST, "参数类型不正确",
                "参数 " + e.getName() + " 的值 " + e.getValue() + " 无法解析为 " + expected, request));
    }

    /** 缺必填查询参数（例如 `GET /api/orders` 不传 `userId`）。 */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ProblemDetail> handleMissingParameter(MissingServletRequestParameterException e,
                                                                HttpServletRequest request) {
        return respond(problem(HttpStatus.BAD_REQUEST, "缺少必要参数",
                "缺少必要参数：" + e.getParameterName() + "（" + e.getParameterType() + "）", request));
    }

    /** 请求体读不出来：空 body、坏 JSON、字段类型不对。 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleUnreadableBody(HttpMessageNotReadableException e,
                                                              HttpServletRequest request) {
        return respond(problem(HttpStatus.BAD_REQUEST, "请求体无法解析", readableReason(e), request));
    }

    /** 路径写错：404，不是服务故障。detail 用"方法 + 路径"指回去。 */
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

    /** 方法写错：405，并列出支持的方法。 */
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

    /** Content-Type 不对：415，说清只收什么（原来落到 `/error` 带整条堆栈）。 */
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

    /** Accept 满足不了：406，说清只能产出什么（原来是 406 + 空 body）。 */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<ProblemDetail> handleNotAcceptable(HttpMediaTypeNotAcceptableException e,
                                                             HttpServletRequest request) {
        List<String> producible = e.getSupportedMediaTypes().stream().map(MediaType::toString).toList();
        ProblemDetail problem = problem(HttpStatus.NOT_ACCEPTABLE, "无法产出客户端要求的格式",
                "Accept 指定的类型无法产出，本接口只能产出 " + String.join("/", producible), request);
        problem.setProperty("producible", producible);
        return respond(problem);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleInvalidBody(MethodArgumentNotValidException e,
                                                           HttpServletRequest request) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors().stream()
                .sorted((left, right) -> left.getField().compareTo(right.getField()))
                .forEach(error -> fieldErrors.putIfAbsent(error.getField(),
                        error.getDefaultMessage() == null ? "不合法" : error.getDefaultMessage()));
        String detail = fieldErrors.isEmpty()
                ? "请求参数校验失败"
                : fieldErrors.entrySet().stream()
                        .map(entry -> entry.getKey() + " " + entry.getValue())
                        .findFirst()
                        .orElse("请求参数校验失败");
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "请求参数校验失败", detail, request);
        if (!fieldErrors.isEmpty()) {
            problem.setProperty("errors", fieldErrors);
        }
        return respond(problem);
    }

    /**
     * 兜底：只接 {@link RuntimeException}。
     *
     * <p>接 {@code Exception} 会把 Spring 的 404/405 也吞进来；已经是 {@link ErrorResponse} 的异常
     * 保留自己的状态码与响应体，但英文标题换中文、缺的 type/instance 补上。</p>
     */
    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(RuntimeException e, HttpServletRequest request) {
        if (e instanceof ErrorResponse errorResponse) {
            ProblemDetail body = errorResponse.getBody();
            HttpStatus status = HttpStatus.resolve(body.getStatus());
            if (status != null && Objects.equals(body.getTitle(), status.getReasonPhrase())) {
                body.setTitle(titleOf(status));
            }
            if (body.getType() == null) {
                body.setType(URI.create("about:blank"));
            }
            if (body.getInstance() == null) {
                body.setInstance(URI.create(request.getRequestURI()));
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
     * <p>{@code ResponseEntity} 上给了具体 Content-Type 后 Spring 不再按 {@code Accept} 选转换器，
     * 否则 {@code Accept: application/xml} 打 4xx 会得到空 body（协商失败没东西可写）。</p>
     */
    private static ResponseEntity<ProblemDetail> respond(ProblemDetail problem) {
        return ResponseEntity.status(problem.getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    /** 取最内层 cause 的消息：数据库说"哪一列/哪条语法"都在最内层。 */
    private static String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        String message = "";
        while (current != null) {
            if (current.getMessage() != null && !current.getMessage().isBlank()) {
                message = current.getMessage();
            }
            current = current.getCause();
        }
        return message.strip();
    }

    /**
     * 请求体读不懂时说人话，并砍掉 {@code at [Source: ...]} 尾巴。
     *
     * <p>分类看<b>整条异常链</b>：外层是 {@code JSON parse error: Unexpected character ...}，
     * 最内层只剩 {@code expected a value at [Source: ...]}，只读最内层会把"语法错"误判成"字段类型错"。</p>
     */
    private static String readableReason(HttpMessageNotReadableException e) {
        String chain = (e.getMessage() == null ? "" : e.getMessage()) + " " + rootMessage(e);
        int sourceIndex = chain.indexOf(" at [Source:");
        String firstLine = (sourceIndex > 0 ? chain.substring(0, sourceIndex) : chain)
                .lines().findFirst().orElse("").strip();
        if (firstLine.isBlank()) {
            return "请求体不是合法 JSON，或字段类型与接口定义不一致";
        }
        if (chain.contains("Required request body is missing")) {
            return "缺少请求体：该接口需要 JSON 请求体";
        }
        if (chain.contains("Unexpected character") || chain.contains("Unexpected end-of-input")
                || chain.contains("Unrecognized token") || chain.contains("was expecting")
                || chain.contains("Unexpected token") || chain.contains("expected a value")) {
            return "请求体不是合法 JSON，请检查引号、括号与逗号";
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
            429, "请求过于频繁",
            500, "服务器内部错误",
            503, "服务不可用");

    private static String titleOf(HttpStatus status) {
        return TITLES.getOrDefault(status.value(), status.getReasonPhrase());
    }
}