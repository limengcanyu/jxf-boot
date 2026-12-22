package org.asura.multi.datasource.transaction.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.asura.multi.datasource.transaction.exception.ResourceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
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
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 统一异常输出，格式遵循 RFC 9457（{@link ProblemDetail}）。
 *
 * <p>出口按"调用方该怎么办"分五类：<b>409</b> 是"数据状态变了，读一次再重试"（唯一键重复、乐观锁失败）；
 * <b>400</b> 是"请求本身错了，改参数再发"；<b>404 / 405 / 415 / 406</b> 是路径、方法、Content-Type、
 * Accept 写错；<b>500</b> 才是服务自己出错（跨库写入已由切面回滚，整单重试即可）。</p>
 *
 * <p>三条踩过的坑：①<b>乐观锁冲突原来是 500</b>——六个并发改名实测 1 个 200、5 个 500，body 还是带堆栈的
 * {@code {timestamp,status,error,trace,...}}。这不是服务故障，调用方重读一次再改名就成，必须 409；
 * ②{@code @RestControllerAdvice} 不写 {@code @Order} 时优先级最低，框架的 4xx 归谁接不确定；
 * ③<b>没显式接住的 4xx / 5xx 会落到容器 {@code /error}</b>，回来的既不是 problem+json 也不是中文，
 * 本机（devtools 在 runtime classpath，它把 {@code server.error.include-stacktrace} 设成 always）
 * 连整条堆栈都吐给客户端——PUT 打 405、未知路径打 404、乐观锁 500 都实测如此。</p>
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /** 资源不存在 → 404。 */
    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleNotFound(ResourceNotFoundException e, HttpServletRequest request) {
        return respond(problem(HttpStatus.NOT_FOUND, "资源不存在", e.getMessage(), request));
    }

    /**
     * 乐观锁失败 → 409。
     *
     * <p>只有"先读后写 + version 校验"的路径会出现（本模块的 {@code rename}）。原来没有处理器，
     * 直接掉进容器 {@code /error} 变成 500，调用方以为是服务挂了，实际上它自己重试一次就能成功。</p>
     */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ProblemDetail> handleOptimisticLock(OptimisticLockingFailureException e,
                                                              HttpServletRequest request) {
        log.debug("乐观锁冲突，调用方应重试", e);
        return respond(problem(HttpStatus.CONFLICT, "数据已被并发修改",
                e.getMessage() == null ? "数据已被并发修改，请重试" : e.getMessage(), request));
    }

    /**
     * 唯一键冲突 → 409。
     *
     * <p>必须与下面的 {@link DataIntegrityViolationException} 分开写：它是后者的子类，
     * 用一个方法接会把"重复创建"降级成"参数不合法"。</p>
     */
    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<ProblemDetail> handleDuplicate(DuplicateKeyException e, HttpServletRequest request) {
        return respond(problem(HttpStatus.CONFLICT, "记录已存在", "记录已存在，不能重复创建", request));
    }

    /** 其余完整性约束（字段超长、非空约束）→ 400，detail 带上数据库原话方便定位是哪一列。 */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetail> handleIntegrity(DataIntegrityViolationException e,
                                                         HttpServletRequest request) {
        log.warn("数据完整性校验失败", e);
        return respond(problem(HttpStatus.BAD_REQUEST, "数据不满足约束", integrityDetail(e), request));
    }

    /** 参数不合法（空编码、超长名字、空数组等）→ 400。 */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> handleIllegalArgument(IllegalArgumentException e,
                                                               HttpServletRequest request) {
        return respond(problem(HttpStatus.BAD_REQUEST, "请求参数不合法", e.getMessage(), request));
    }

    /**
     * 依赖的库连不上 → 503。
     *
     * <p>真机实测：把 Mongo 容器停掉再打 {@code /aggregate}，MySQL 会正确回滚（不留残行），但对外是
     * <b>500「服务器内部错误」</b>。这个状态码会让调用方和监控都把"下游暂时不可用"当成"本服务有 bug"，
     * 而它其实是可重试的——503 才准确。</p>
     */
    @ExceptionHandler(DataAccessResourceFailureException.class)
    public ResponseEntity<ProblemDetail> handleRepositoryUnavailable(DataAccessResourceFailureException e,
                                                                     HttpServletRequest request) {
        log.error("依赖的数据库不可用", e);
        return respond(problem(HttpStatus.SERVICE_UNAVAILABLE, "依赖的数据库暂时不可用",
                "数据库暂时连不上，写入已回滚，请稍后重试", request));
    }

    /** 业务执行到一半失败 → 500：写入已由切面回滚，客户端整单重试即可。 */
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ProblemDetail> handleIllegalState(IllegalStateException e, HttpServletRequest request) {
        log.error("业务执行失败，已按事务边界回滚", e);
        return respond(problem(HttpStatus.INTERNAL_SERVER_ERROR, "业务执行失败",
                "处理失败，相关写入已全部回滚，请整单重试", request));
    }

    /**
     * {@code ?failAfter=abc} 这类参数类型错 → 400。
     *
     * <p>原来它被 {@link IllegalArgumentException} 那条接住（{@code MethodArgumentTypeMismatchException}
     * 是它的子类），detail 直接是 Spring 的英文原话 {@code Invalid boolean value [abc]}。</p>
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ProblemDetail> handleTypeMismatch(MethodArgumentTypeMismatchException e,
                                                           HttpServletRequest request) {
        return respond(problem(HttpStatus.BAD_REQUEST, "参数类型不匹配",
                "参数 " + e.getName() + " 的值 " + e.getValue() + " 无法转换为需要的类型", request));
    }

    /** 必填参数没给 → 400，把参数名说清楚。 */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ProblemDetail> handleMissingParameter(MissingServletRequestParameterException e,
                                                                HttpServletRequest request) {
        return respond(problem(HttpStatus.BAD_REQUEST, "缺少必需参数",
                "缺少必需参数 " + e.getParameterName() + "（" + e.getParameterType() + "）", request));
    }

    /**
     * 请求体读不出来 → 400。
     *
     * <p>本模块的接口都用 {@code @RequestParam}，正常走不到这里；但一旦有人加了 JSON 接口，
     * 没有这条就会把 {@code Required request body is missing: public ...}（含类名与方法签名）回给客户端。</p>
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleUnreadableBody(HttpMessageNotReadableException e,
                                                              HttpServletRequest request) {
        return respond(problem(HttpStatus.BAD_REQUEST, "请求体无法解析", readableReason(e), request));
    }

    /** 路径写错 → 404。detail 用"方法 + 路径"指回去，别只回半截资源名。 */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ProblemDetail> handleNoResource(NoResourceFoundException e, HttpServletRequest request) {
        return respond(problem(HttpStatus.NOT_FOUND, "接口不存在",
                "接口不存在：" + request.getMethod() + " " + request.getRequestURI(), request));
    }

    /** 关掉静态资源映射后走这条，效果同上。 */
    @ExceptionHandler(NoHandlerFoundException.class)
    public ResponseEntity<ProblemDetail> handleNoHandler(NoHandlerFoundException e, HttpServletRequest request) {
        return respond(problem(HttpStatus.NOT_FOUND, "接口不存在",
                "接口不存在：" + e.getHttpMethod() + " " + e.getRequestURL(), request));
    }

    /** 方法不支持 → 405，顺带告诉调用方哪些方法可用。 */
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

    /** Content-Type 不对 → 415：说清只收什么。 */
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

    /** Accept 要的格式产不出来 → 406：说清只能产出什么，别回空 body。 */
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
     * 已经是 {@link ErrorResponse} 的异常保留自己的状态码与响应体，但标题是框架英文 reason phrase 的换中文。</p>
     */
    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(RuntimeException e, HttpServletRequest request) {
        if (e instanceof ErrorResponse errorResponse) {
            ProblemDetail body = errorResponse.getBody();
            HttpStatus status = HttpStatus.resolve(body.getStatus());
            if (status != null && Objects.equals(body.getTitle(), status.getReasonPhrase())) {
                body.setTitle(titleOf(status));
            }
            if (body.getInstance() == null && request != null) {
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

    /** 完整性错误的 detail：优先取最内层 cause 的原话（通常是 MySQL 的哪一列），没有就给兜底。 */
    private static String integrityDetail(DataIntegrityViolationException e) {
        // getMostSpecificCause() 保证非 null（没有 cause 时返回自身），所以不需要判空
        String message = e.getMostSpecificCause().getMessage();
        return message == null || message.isBlank() ? "数据不满足约束" : message;
    }

    /** 请求体读不懂时说人话，并砍掉 {@code at [Source: ...]} 尾巴（那是给写代码的人看的）。 */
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