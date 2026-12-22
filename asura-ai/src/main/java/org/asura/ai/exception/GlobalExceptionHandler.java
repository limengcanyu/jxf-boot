package org.asura.ai.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.http.converter.HttpMessageNotReadableException;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 全局异常处理器。
 *
 * <p>响应体形状固定为 {@code {error, status, details?}}——前端拦截器按 {@code status} 决定
 * "踢回登录页 / 弹错误文案 / 弹通用提示"，改形状会连带改前端。
 *
 * <p>出口按「谁的问题」分档：
 * <ul>
 *   <li>400：请求写错了（缺参数、类型不对、body 读不出来、校验失败、上传格式不对）或业务规则拒绝
 *       （{@link BusinessException}）——只有这一类把 message 原样回给调用方；</li>
 *   <li>401：凭据不对；404：路径不存在；405：方法不对；415：Content-Type 不对；</li>
 *   <li>500：服务端自己出错，统一文案，原始异常只进日志。</li>
 * </ul>
 *
 * <p>{@code @Order(HIGHEST_PRECEDENCE)} 不能省：不写时默认最低优先级，Spring 自带的
 * {@code ProblemDetailsExceptionHandler} 会先接走框架异常，自己写的分支一条都跑不到。
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * Jackson 拒绝"小数塞进整型字段"时的措辞，形如
     * {@code Cannot coerce Floating-point value (1.9) to `int` value}。
     */
    private static final Pattern FLOATING_VALUE =
            Pattern.compile("Floating-point value \\((-?\\d+(?:\\.\\d+)?(?:[eE][-+]?\\d+)?)\\)");

    /** 引用链的最后一段：{@code ... Document["fileSize"]} */
    private static final Pattern LAST_FIELD = Pattern.compile("\\[\"([^\"]+)\"\\]");

    private static final Logger logger = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** 业务规则拒绝：400 + 原样文案。 */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Map<String, Object>> handleBusinessException(BusinessException e) {
        logger.warn("业务规则拒绝: {}", e.getMessage());
        return body(HttpStatus.BAD_REQUEST, Map.of("error", String.valueOf(e.getMessage())));
    }

    /** 参数不合法（分页越界、分类成环、问题为空……）：也是调用方要改的，保留原文案。 */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleIllegalArgumentException(IllegalArgumentException e) {
        return body(HttpStatus.BAD_REQUEST, Map.of("error", String.valueOf(e.getMessage())));
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<Map<String, Object>> handleBadCredentialsException(BadCredentialsException e) {
        logger.error("认证失败", e);
        return body(HttpStatus.UNAUTHORIZED, Map.of("error", "用户名或密码错误"));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidationException(MethodArgumentNotValidException e) {
        Map<String, String> errors = new HashMap<>();

        // 同一个字段可能同时违反多条约束（"   " 既是空、又不满足 min=3），而 details 是
        // Map<字段, 一句话>，只能留一条。原来 put 谁最后谁赢，文案随 Bean Validation 的遍历顺序漂移；
        // 这里定一条规则：**"不能为空"优先**——空值是最贴近根因的解释，
        // 告诉用户"至少 3 个字符"对他其实没用。
        e.getBindingResult().getAllErrors().forEach(error -> {
            String fieldName = ((FieldError) error).getField();
            String errorMessage = error.getDefaultMessage();
            errors.merge(fieldName, errorMessage, GlobalExceptionHandler::preferRootCause);
        });

        Map<String, Object> payload = new HashMap<>();
        payload.put("error", "参数校验失败");
        payload.put("details", errors);
        return body(HttpStatus.BAD_REQUEST, payload);
    }

    /** 缺必填查询参数：点名是哪一个，别让调用方去猜。 */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Map<String, Object>> handleMissingParameter(MissingServletRequestParameterException e) {
        return body(HttpStatus.BAD_REQUEST, Map.of("error", "缺少必要参数：" + e.getParameterName()));
    }

    /** 参数类型不对（`?page=abc`）：只说"哪个参数不对"，不回退到框架那句带类名的英文。 */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, Object>> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        String expected = e.getRequiredType() == null ? "合法值" : e.getRequiredType().getSimpleName();
        return body(HttpStatus.BAD_REQUEST,
                Map.of("error", "参数 " + e.getName() + " 的值无法解析为 " + expected + "：" + e.getValue()));
    }

    /** 请求体读不出来：空 body、坏 JSON、字段类型不对、字段名拼错。 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> handleUnreadableBody(HttpMessageNotReadableException e) {
        String unknownField = unknownFieldOf(e);
        if (unknownField != null) {
            // Jackson 原文是 `Unrecognized field "id" (class org.asura.ai.dto.RegisterRequest), not marked as ignorable`，
            // 里面带着全类名，对调用方没有意义；这里换成一句能直接贴到前端提示里的话，并单独给出字段名。
            return body(HttpStatus.BAD_REQUEST, Map.of(
                    "error", "请求体包含未知字段：" + unknownField + "，请检查字段拼写",
                    "field", unknownField));
        }
        // 小数给了整数字段：fileSize 是 Long、sortOrder 是 Integer。Jackson 默认
        // ACCEPT_FLOAT_AS_INT=true 会把 1024.9 静默截成 1024，关掉后在这里被拒；
        // 不加这条就会把 Jackson 原文（含 from Floating-point value）直接回给前端。
        // 这里必须用未裁剪的原文：readableReason 会把 " at [Source:" 之后整段砍掉，
        // 而字段名恰恰在后面的引用链 (through reference chain: ...["fileSize"]) 里，
        // 用裁剪后的消息去取字段只能取到"该字段"。
        String raw = e.getMostSpecificCause().getMessage() == null
                ? "" : e.getMostSpecificCause().getMessage();
        Matcher floating = FLOATING_VALUE.matcher(raw);
        if (floating.find()) {
            String field = lastFieldOf(raw);
            return body(HttpStatus.BAD_REQUEST, Map.of(
                    "error", "字段 " + field + " 只能是整数，收到小数 " + floating.group(1),
                    "field", field));
        }
        return body(HttpStatus.BAD_REQUEST, Map.of("error", readableReason(e)));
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

    /** 上传请求不是 multipart（或压根没有文件部件）。 */
    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<Map<String, Object>> handleMultipartException(MultipartException e) {
        return body(HttpStatus.BAD_REQUEST, Map.of("error", "上传请求必须是 multipart/form-data，且需要带文件部件"));
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<Map<String, Object>> handleMissingPart(MissingServletRequestPartException e) {
        return body(HttpStatus.BAD_REQUEST, Map.of("error", "缺少文件部件：" + e.getRequestPartName()));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, Object>> handleMaxUploadSizeExceededException(MaxUploadSizeExceededException e) {
        logger.error("文件上传大小超限", e);
        return body(HttpStatus.BAD_REQUEST, Map.of("error", "上传文件大小超过限制"));
    }

    /**
     * 按 id 取资源但库里没有：404。
     *
     * <p>这一条替代了控制器里的 {@code ResponseEntity.notFound().build()}——那种 404 没有 body，
     * 前端按 {@code {error,status}} 解析会拿到空字符串，只好自己编一句"操作失败"。
     */
    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleResourceNotFound(ResourceNotFoundException e) {
        return body(HttpStatus.NOT_FOUND, Map.of("error", String.valueOf(e.getMessage())));
    }

    /**
     * 唯一键被占用（用户名/邮箱已存在）：409，不是 400 也不是 500。
     *
     * <p>400 会让客户端以为是输入格式错了、去改格式；500 会让它当服务故障重试。
     * 409 才是"请求合法，但与已有资源冲突"的正确表达。
     */
    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<Map<String, Object>> handleConflictException(ConflictException e) {
        logger.warn("资源冲突: {}", e.getMessage());
        return body(HttpStatus.CONFLICT, Map.of("error", String.valueOf(e.getMessage())));
    }

    /** 路径写错：404，不是服务故障。 */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(NoResourceFoundException e) {
        String path = e.getResourcePath();
        return body(HttpStatus.NOT_FOUND,
                Map.of("error", "资源不存在：" + (path.startsWith("/") ? path : "/" + path)));
    }

    /** 方法写错：405，并列出支持的方法。 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Map<String, Object>> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        return body(HttpStatus.METHOD_NOT_ALLOWED,
                Map.of("error", "请求方法不支持，该路径支持：" + e.getSupportedHttpMethods()));
    }

    /**
     * Content-Type 不对：415，并列出该路径接受的类型。
     *
     * <p>实测 {@code POST /api/auth/login} 带 {@code text/plain} 返回的是 **500「系统内部错误」**：
     * {@code HttpMediaTypeNotSupportedException} 继承 {@code ServletException}，没人显式接就落进兜底。
     * 登录接口是 {@code permitAll}，所以这条不需要 token 就能打到。</p>
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Map<String, Object>> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        String supported = e.getSupportedMediaTypes().isEmpty()
                ? "未知" : e.getSupportedMediaTypes().toString();
        return body(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                Map.of("error", "Content-Type 不支持：" + e.getContentType() + "，该路径支持：" + supported));
    }

    /**
     * 兜底：服务端自己出错。
     *
     * <p>注意这里**不再**接 {@code RuntimeException} 并回 400——NPE、数据库连不上、
     * 模型返回空内容都属于服务故障，回 400 会让调用方以为是自己的请求有问题而反复重试，
     * 同时把内部异常文案（可能带 SQL、连接串）泄漏出去。
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleException(Exception e) {
        logger.error("系统异常", e);
        return body(HttpStatus.INTERNAL_SERVER_ERROR, Map.of("error", "系统内部错误"));
    }

    /** 同一字段多条校验消息时挑一条：空值类优先，其余保留先到的那条。 */
    private static String preferRootCause(String existing, String candidate) {
        if (existing.contains("不能为空")) {
            return existing;
        }
        return candidate.contains("不能为空") ? candidate : existing;
    }

    private ResponseEntity<Map<String, Object>> body(HttpStatus status, Map<String, Object> payload) {
        Map<String, Object> response = new HashMap<>(payload);
        response.put("status", status.value());
        return ResponseEntity.status(status).body(response);
    }

    /**
     * 从异常链里找出「未知字段」的名字，找不到返回 {@code null}。
     *
     * <p>Jackson 2 把这个异常放在 {@code com.fasterxml.jackson.databind.exc}，Jackson 3 放在
     * {@code tools.jackson.databind.exc}——同名同义但类型不兼容，硬 import 一个就把模块钉死在某条升级路径上。
     * 所以按类名匹配，再用反射取字段名；取不到就退回通用文案，不因为"读不到名字"再抛一个 500。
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

    private static String readableReason(Throwable throwable) {
        Throwable current = throwable;
        String message = null;
        while (current != null) {
            if (current.getMessage() != null && !current.getMessage().isBlank()) {
                message = current.getMessage();
            }
            // 防御自引用的 cause 链（getCause() 返回 this）：照原样 while 下去会死循环，请求永远不返回
            Throwable next = current.getCause();
            current = next == current ? null : next;
        }
        if (message == null) {
            return "请求体无法解析";
        }
        int sourceIndex = message.indexOf(" at [Source:");
        return (sourceIndex > 0 ? message.substring(0, sourceIndex) : message).strip();
    }
}
