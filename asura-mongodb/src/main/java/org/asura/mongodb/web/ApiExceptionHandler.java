package org.asura.mongodb.web;

import jakarta.servlet.http.HttpServletRequest;
import org.asura.mongodb.exception.InsufficientStockException;
import org.asura.mongodb.exception.ProductNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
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
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 统一异常出口，全部输出 RFC 9457 {@code application/problem+json}。
 *
 * <p>分工是"谁的错谁背"：
 * <ul>
 *   <li>400 —— 请求本身不成立（参数类型对不上、必填参数没给、JSON 读不懂、业务参数越界）；</li>
 *   <li>404 —— 引用的商品不存在，或路径根本不存在；</li>
 *   <li>405 / 406 / 415 —— 方法、Accept、Content-Type 不对；</li>
 *   <li>409 —— 当前状态不允许这次操作（库存不足、版本冲突、事务 WriteConflict、库存相加溢出）；</li>
 *   <li>503 —— 数据库连不上，过一会儿再来；</li>
 *   <li>500 —— 真的没预料到，只回一句通用话术，堆栈只进日志。</li>
 * </ul>
 *
 * <p><b>光打开 {@code spring.mvc.problemdetails.enabled} 不算信封统一</b>：那只是把容器换成
 * {@code ProblemDetail}，内容还是框架的英文原话（{@code "No static resource mongo/nope."}、
 * {@code "Method 'PUT' is not supported."}、坏 JSON 只说 {@code "Failed to read request"}），
 * 而且不写 {@code instance}。真机实测这六类错误全是英文、都给不出"该传什么"。
 *
 * <p>两个细节别省：①每个错误响应显式写 {@code application/problem+json}，否则错误体自己还要过一次
 * 内容协商（{@code Accept: application/xml} 时 406 就没东西可写）；②{@code type} 显式写
 * {@code about:blank}，{@code forStatusAndDetail} 造出来的默认是 {@code null}。
 */
@RestControllerAdvice
// 必须排在 Boot 自带的 ProblemDetailsExceptionHandler 之前：它也是一个 @ControllerAdvice，
// 且把 HttpMessageNotReadableException 声明成了处理器。不写 @Order 时我们是 LOWEST_PRECEDENCE，
// 它的 "Failed to read request." 会先命中，中文提示永远跑不到。
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ProductNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleNotFound(ProductNotFoundException e, HttpServletRequest request) {
        log.warn("商品不存在: {}", e.getMessage());
        return respond(problem(HttpStatus.NOT_FOUND, "商品不存在", e.getMessage(), request));
    }

    @ExceptionHandler(InsufficientStockException.class)
    public ResponseEntity<ProblemDetail> handleInsufficientStock(InsufficientStockException e,
                                                                 HttpServletRequest request) {
        log.warn("库存不足: {}", e.getMessage());
        return respond(problem(HttpStatus.CONFLICT, "库存不足", e.getMessage(), request));
    }

    /**
     * 乐观锁冲突：两个请求读到同一版本、都尝试写入，后到的那个被 {@code @Version} 挡下。
     *
     * <p>这不是"服务器坏了"——数据没被覆盖，调用方重试即可。
     */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ProblemDetail> handleOptimisticLock(OptimisticLockingFailureException e,
                                                              HttpServletRequest request) {
        log.warn("乐观锁冲突，可重试: {}", e.getMessage());
        return respond(problem(HttpStatus.CONFLICT, "并发更新冲突",
                "商品已被其他请求修改，请读取最新数据后重试", request));
    }

    /**
     * 事务里的并发写冲突。
     *
     * <p>{@code com.mongodb.MongoWriteException} 被 Spring 翻译成
     * {@link DataIntegrityViolationException}，<b>不是</b> {@code OptimisticLockingFailureException}，
     * 所以上面那个处理器永远接不到它。真机 12 并发转移同一对商品实测：2 个 200、<b>10 个 500</b>
     * ——数据是对的（冲突的事务整体回滚），但那 10 个客户端被引导去"联系运维"，
     * 而 Mongo 自己就在响应的 {@code errorLabels} 里写着 {@code TransientTransactionError}（可重试）。
     *
     * <p>区分两种：可重试的 WriteConflict 回 409 并明说"重试"；其余（唯一键冲突之类）也是 409，但不鼓励无脑重试。
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetail> handleDataIntegrity(DataIntegrityViolationException e,
                                                             HttpServletRequest request) {
        if (isTransientTransactionError(e)) {
            log.warn("事务写冲突，可重试: {}", mostSpecificMessage(e));
            return respond(problem(HttpStatus.CONFLICT, "并发更新冲突",
                    "有其他事务正在修改同一条数据，请稍后重试", request));
        }
        log.warn("数据完整性冲突: {}", mostSpecificMessage(e));
        return respond(problem(HttpStatus.CONFLICT, "数据冲突",
                "本次写入与已有数据冲突，请核对后重试", request));
    }

    /** 数据库连不上：不是调用方的错，也不是"服务器内部错误"，回 503 让网关/客户端退避重试。 */
    @ExceptionHandler(DataAccessResourceFailureException.class)
    public ResponseEntity<ProblemDetail> handleDataAccessFailure(DataAccessResourceFailureException e,
                                                                 HttpServletRequest request) {
        log.error("数据库不可用: {}", mostSpecificMessage(e));
        return respond(problem(HttpStatus.SERVICE_UNAVAILABLE, "数据库暂不可用",
                "数据服务暂时不可用，请稍后重试", request));
    }

    /** 库存相加溢出 {@code Math.addExact}：请求数量本身把库存顶出了 int 范围。 */
    @ExceptionHandler(ArithmeticException.class)
    public ResponseEntity<ProblemDetail> handleOverflow(ArithmeticException e, HttpServletRequest request) {
        log.warn("数值溢出: {}", e.getMessage());
        return respond(problem(HttpStatus.CONFLICT, "库存溢出",
                "库存数量超出可表示范围，请核对转移数量", request));
    }

    /**
     * 请求体字段校验失败（{@code @Valid} + Bean Validation）。
     *
     * <p>不打这一层的话，{@code MethodArgumentNotValidException} 会被框架的
     * {@code ProblemDetailsExceptionHandler} 接住，回的是英文 {@code "Invalid request content."}、
     * 不说是哪个字段错了——而这个模块其余 4xx 都是中文、都带 {@code instance}，
     * 同一个接口同一个状态码会出现两种错误形状。
     *
     * <p>字段顺序按 Bean Validation 的遍历顺序，用 {@code putIfAbsent} 保留先到的一条：
     * 一个字段被 {@code @NotBlank} 与 {@code @Size} 同时判错时（{@code "@Size"} 不拦 null，
     * 但 {@code "  "} trim 成 null 后只剩 {@code @NotBlank}），先到的就是根因。
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleValidation(MethodArgumentNotValidException e,
                                                          HttpServletRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError error : e.getBindingResult().getFieldErrors()) {
            errors.putIfAbsent(error.getField(), error.getDefaultMessage());
        }
        log.warn("参数校验失败: {}", errors);
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "参数校验失败", "请求体字段不合法", request);
        problem.setProperty("errors", errors);
        return respond(problem);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> handleIllegalArgument(IllegalArgumentException e,
                                                               HttpServletRequest request) {
        log.warn("参数不合法: {}", e.getMessage());
        return respond(problem(HttpStatus.BAD_REQUEST, "参数不合法", e.getMessage(), request));
    }

    /**
     * 请求体读不懂：JSON 语法错、字段类型不匹配（{@code "price":"abc"}）都落这里。
     *
     * <p>不接的话框架只回一句 {@code "Failed to read request"}，调用方不知道是自己的 JSON 坏了
     * 还是服务端坏了；这里区分"语法错"与"类型错"，类型错保留 Jackson 的首句（能指出是哪个字段）。
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleUnreadable(HttpMessageNotReadableException e,
                                                          HttpServletRequest request) {
        ProblemDetail detail = problem(HttpStatus.BAD_REQUEST, "请求体无法解析", unreadableDetail(e), request);
        String unknownField = unknownFieldOf(e);
        if (unknownField != null) {
            // Jackson 原文是 `Unrecognized field "id" (class org.asura.mongodb.domain.Product), not marked as ignorable`：
            // 带全类名，且被当成"类型不一致"讲会误导调用方。换成人话并把字段名单独平铺出去。
            detail.setDetail("请求体包含未知字段：" + unknownField + "，请检查字段拼写");
            detail.setProperty("field", unknownField);
        }
        return respond(detail);
    }

    /** {@code ?page=abc} 这类：参数名和原值都要回给调用方，否则它只能猜是哪个参数错了。 */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ProblemDetail> handleTypeMismatch(MethodArgumentTypeMismatchException e,
                                                            HttpServletRequest request) {
        return respond(problem(HttpStatus.BAD_REQUEST, "参数类型不匹配",
                "参数 " + e.getName() + " 的值 " + e.getValue() + " 无法转换为需要的类型", request));
    }

    /** 必填参数没给：把参数名说清楚（框架原文 "Required parameter 'quantity' is not present."）。 */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ProblemDetail> handleMissingParameter(MissingServletRequestParameterException e,
                                                                HttpServletRequest request) {
        return respond(problem(HttpStatus.BAD_REQUEST, "缺少必需参数",
                "缺少必需参数 " + e.getParameterName() + "（" + e.getParameterType() + "）", request));
    }

    /** 路径不存在。默认 detail 是 "No static resource mongo/nope."，别照抄给客户端。 */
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

    /** 路径对、方法不对：要把"这个接口支持哪些方法"告诉客户端。 */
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

    /** Content-Type 不对：说清只收什么（框架原文 "Content-Type 'text/plain;charset=UTF-8' is not supported."）。 */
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

    /**
     * 客户端 Accept 要的格式产不出来。
     *
     * <p>错误响应自己也要过内容协商：不显式写死 Content-Type 时，
     * {@code Accept: application/xml} 打 405/406 的 body 是空的。
     */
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
     * 兜底。
     *
     * <p>用 {@code RuntimeException} 而不是 {@code Exception}：Spring 自己的 404
     * （{@code NoResourceFoundException}）、405（{@code HttpRequestMethodNotSupportedException}）
     * 继承的是 {@code ServletException}，收进来会把"路径写错"变成 500。已经带
     * {@link ErrorResponse} 的异常保留它自己的状态码，但标题若是框架默认的英文 reason phrase 就换中文。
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
     * 否则 {@code Accept: application/xml} 打 404/405/406 会得到空 body。
     */
    private static ResponseEntity<ProblemDetail> respond(ProblemDetail problem) {
        return ResponseEntity.status(problem.getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    /**
     * 是不是"可重试的事务冲突"。
     *
     * <p>Mongo 在响应里带 {@code errorLabels:["TransientTransactionError"]}，Spring 翻译异常时
     * 只保留错误码与错误文本，所以这里沿 cause 链找：错误文本里的 {@code WriteConflict} /
     * {@code TransientTransactionError}，或错误码 112。
     */
    private static boolean isTransientTransactionError(Throwable e) {
        for (Throwable cause = e; cause != null && cause != cause.getCause(); cause = cause.getCause()) {
            String message = cause.getMessage();
            if (message != null && (message.contains("WriteConflict")
                    || message.contains("TransientTransactionError")
                    || message.contains("error 112"))) {
                return true;
            }
        }
        return false;
    }

    /** 取根因的消息；没有消息时退回异常类名，避免拼出 "null"。 */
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

    private static String mostSpecificMessage(Throwable e) {
        Throwable cursor = e;
        while (cursor.getCause() != null && cursor.getCause() != cursor) {
            cursor = cursor.getCause();
        }
        String message = cursor.getMessage();
        return message == null ? cursor.getClass().getSimpleName() : message;
    }

    /**
     * 请求体读不懂时说人话。
     *
     * <p>Jackson 的报错分两种：语法错（{@code Unexpected character 'b' (code 98)}）只能提示检查格式；
     * 类型错（{@code Cannot deserialize value of type ... from String "abc"}）能指出字段，保留首句。
     * 两种都只取第一行并去掉 {@code at [Source: ...]} 尾巴——那是给写代码的人看的，不是给调用方看的。
     */
    private static String unreadableDetail(HttpMessageNotReadableException e) {
        String message = mostSpecificMessage(e);
        String firstLine = message.lines().findFirst().orElse(message);
        int sourceAt = firstLine.indexOf(" at [Source");
        if (sourceAt > 0) {
            firstLine = firstLine.substring(0, sourceAt);
        }
        if (firstLine.contains("Unexpected character") || firstLine.contains("Unexpected end-of-input")) {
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
            500, "服务器内部错误",
            503, "服务不可用");

    private static String titleOf(HttpStatus status) {
        return TITLES.getOrDefault(status.value(), status.getReasonPhrase());
    }
}