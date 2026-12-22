package org.asura.mybatisplus.sharding.jdbc.web;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import jakarta.servlet.http.HttpServletRequest;

import org.asura.mybatisplus.sharding.jdbc.exception.ApiException;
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
 * <p>出口按"调用方该怎么办"分五类：<b>400</b> 改请求（缺参数 / 类型不对 / 请求体读不出来 / 校验失败 /
 * 超范围 / 分片键没有落点）、<b>404 / 405 / 406 / 415</b> 改 URL 或方法或 Content-Type 或 Accept、
 * <b>409</b> 单号冲突重发一个号、只有 <b>500</b> 才是服务自己出错（503 留给依赖库不可用）。</p>
 *
 * <p>四条踩过的坑：①只留一个 {@code @ExceptionHandler(Exception.class)} 会把上面这些客户端错误全抬成 500，
 * 调用方拿"改参数就能成功"的请求去无限重试；②不写 {@code @Order} 时 advice 是
 * {@code LOWEST_PRECEDENCE}，Boot 自带的 {@code ProblemDetailsExceptionHandler} 会先接走这些异常；
 * ③<b>业务异常原来用 {@code status.getReasonPhrase()} 当标题</b>，于是同一个接口 400 是中文、
 * 404 是 {@code "Not Found"}、500 是 {@code "Internal Server Error"}，客户端没法按 title 展示；
 * ④<b>没接住的 415 / 406 会落到容器 {@code /error}</b>，body 变成
 * {@code {timestamp,status,error,trace,...}} 并带整条堆栈（本机 devtools 在 runtime classpath，
 * 它把 {@code server.error.include-stacktrace} 设成 always）。</p>
 *
 * <p>分片特有的两条：<b>分片键越界不是服务故障</b>——{@code userId=-1} 时 ShardingSphere 报
 * {@code No sharding database route info}，被 Spring 翻成 {@code DataIntegrityViolationException}，
 * 原来直接 500，其实是调用方传了非法分片键（400）；<b>数值超范围同理</b>——
 * {@code amount=999999999999.99} 超出 {@code DECIMAL(12,2)}，MySQL 报 {@code Out of range value}，
 * 也是 400。</p>
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /** 业务异常自带状态码，标题统一用中文（不能拿 {@code getReasonPhrase()} 直接当标题）。 */
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ProblemDetail> handleApiException(ApiException e, HttpServletRequest request) {
        HttpStatus status = e.status();
        return respond(problem(status, titleOf(status), e.getMessage(), request));
    }

    /** 参数不合法（userId 为负、size 超上限、amount 超范围等）→ 400。 */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> handleIllegalArgument(IllegalArgumentException e,
                                                               HttpServletRequest request) {
        return respond(problem(HttpStatus.BAD_REQUEST, "请求参数不合法", e.getMessage(), request));
    }

    /**
     * 数据完整性 / 分片路由问题 → 400。
     *
     * <p>三类要分开说：①唯一键冲突（{@link DuplicateKeyException}，物理表上建了唯一索引）→ 409，
     * 这是"换个单号再发"；②{@code No sharding database route info} → 分片键没有落点（负数、null、
     * 非整数），是调用方传错了；③{@code Out of range value} / {@code Data truncation} → 数值超出列范围。
     * 三条原来全是 500，调用方只能猜。</p>
     */
    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<ProblemDetail> handleDuplicateKey(DuplicateKeyException e, HttpServletRequest request) {
        return respond(problem(HttpStatus.CONFLICT, "订单号已存在", "订单号已存在，请换一个单号再试", request));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetail> handleIntegrity(DataIntegrityViolationException e,
                                                         HttpServletRequest request) {
        String message = rootMessage(e);
        if (message.contains("No sharding database route info")) {
            return respond(problem(HttpStatus.BAD_REQUEST, "分片键没有落点",
                    "分片键必须为正整数：当前的取值没有任何物理库表可以路由", request));
        }
        if (message.contains("Out of range value") || message.contains("Data truncation")) {
            return respond(problem(HttpStatus.BAD_REQUEST, "数值超出范围",
                    "数值超出列的取值范围，请检查金额等数值字段", request));
        }
        log.warn("数据完整性校验失败", e);
        return respond(problem(HttpStatus.BAD_REQUEST, "数据不满足约束",
                message.isBlank() ? "数据不满足约束" : message, request));
    }

    /** 缺必填查询参数（例如 `GET /api/orders` 不传 `userId`）。 */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ProblemDetail> handleMissingParameter(MissingServletRequestParameterException e,
                                                                HttpServletRequest request) {
        return respond(problem(HttpStatus.BAD_REQUEST, "缺少必要参数",
                "缺少必要参数：" + e.getParameterName() + "（" + e.getParameterType() + "）", request));
    }

    /** 参数类型不对（`userId=abc`、`current=abc`）。 */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ProblemDetail> handleTypeMismatch(MethodArgumentTypeMismatchException e,
                                                           HttpServletRequest request) {
        String expected = e.getRequiredType() == null ? "未知类型" : e.getRequiredType().getSimpleName();
        return respond(problem(HttpStatus.BAD_REQUEST, "参数类型不正确",
                "参数 " + e.getName() + " 的值 " + e.getValue() + " 无法解析为 " + expected, request));
    }

    /** 请求体读不出来：空 body、坏 JSON、字段类型不对。 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleUnreadableBody(HttpMessageNotReadableException e,
                                                              HttpServletRequest request) {
        return respond(problem(HttpStatus.BAD_REQUEST, "请求体无法解析", readableReason(e), request));
    }

    /** 路径写错：404，不是服务故障。detail 用"方法 + 路径"指回去，别只回半截资源名。 */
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

    /** 请求体字段校验失败：detail 说一句，errors 把每个字段的原因都带上。 */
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
                        .map(entry -> describe(entry.getKey(), entry.getValue()))
                        .findFirst()
                        .orElse("请求参数校验失败");
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "请求参数校验失败", detail, request);
        if (!fieldErrors.isEmpty()) {
            problem.setProperty("errors", fieldErrors);
        }
        return respond(problem);
    }

    /**
     * 字段名 + 原因拼成一句话。
     * <p>
     * 消息本身已经以字段名开头时不再加前缀：DTO 上的 {@code @NotBlank(message = "orderNo 不能为空")}
     * 拼出来是 {@code "orderNo orderNo 不能为空"}——同一句话里字段名出现两次，看起来像 bug。
     * 只有当消息是"不能为空""不合法"这种不含字段名的短语时才补上前缀。
     */
    private static String describe(String field, String message) {
        if (message.startsWith(field)) {
            return message;
        }
        return field + " " + message;
    }

    /**
     * 兜底：只接 {@link RuntimeException}。
     *
     * <p>接 {@code Exception} 会把 Spring 的 404/405（继承 {@code ServletException}）也吞进来；
     * 已经是 {@link ErrorResponse} 的异常保留自己的状态码与响应体，但英文标题换中文。</p>
     */
    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(RuntimeException e, HttpServletRequest request) {
        if (e instanceof ErrorResponse errorResponse) {
            ProblemDetail body = errorResponse.getBody();
            HttpStatus status = HttpStatus.resolve(body.getStatus());
            if (status != null && Objects.equals(body.getTitle(), status.getReasonPhrase())) {
                body.setTitle(titleOf(status));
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
     * <p>{@code ResponseEntity} 上给了具体 Content-Type 后 Spring 就不再按 {@code Accept} 选转换器，
     * 否则 {@code Accept: application/xml} 打 4xx 会得到空 body（协商失败没东西可写）。</p>
     */
    private static ResponseEntity<ProblemDetail> respond(ProblemDetail problem) {
        return ResponseEntity.status(problem.getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    /** 取最内层 cause 的消息，数据库的"哪一列/哪条语法"都在最内层。 */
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
     * 请求体读不懂时说人话，并砍掉 {@code at [Source: ...]} 尾巴（那是给写代码的人看的）。
     *
     * <p>三类分开：①压根没 body（框架原话 {@code Required request body is missing: public ...}，
     * 带控制器方法签名）；②JSON 语法错（{@code Unexpected character 'b'}）；③字段类型错
     * （{@code Cannot deserialize value of type `long` from String "abc"}）。</p>
     */
    private static String readableReason(HttpMessageNotReadableException e) {
        // 分类要看整条异常链：外层是 "JSON parse error: Unexpected character ..."，最内层只剩
        // "bad token at [Source: ...]"——只读最内层会把"JSON 语法错"误判成"字段类型错"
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
                || chain.contains("Unexpected token")) {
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