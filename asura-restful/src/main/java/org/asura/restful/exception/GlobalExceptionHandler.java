package org.asura.restful.exception;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Path;
import jakarta.validation.ConstraintViolationException;
import org.asura.restful.dto.response.ApiResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 统一异常出口。除下文注明的一处例外，HTTP 状态码与 body 里的 {@code code} 一致。
 *
 * <p>例外：{@link BusinessException} 的 code 没能映射到合法 HTTP 状态（如自造的 999）时，
 * HTTP 回落到 500、body 里保留原始业务码——调用方据此能区分"未知业务码"与"真的 500"。
 *
 * <p>每条错误响应都显式声明 {@code Content-Type: application/json}：不声明时 Spring 会按调用方的
 * {@code Accept} 再协商一次，{@code Accept: application/xml} 下所有错误都变成"状态码对、body 为空"。
 *
 * <p>补三类原来漏掉的：路径不存在（{@link NoResourceFoundException}）、方法不支持
 * （{@link HttpRequestMethodNotSupportedException}）、请求体不可读
 * （{@link HttpMessageNotReadableException}）。前两类原来被最后的
 * {@code @ExceptionHandler(Exception.class)} 兜走，返回 500——访问一个拼错的 URL
 * 或对只支持 GET 的接口发 POST，都会得到"系统内部错误"，日志里还打一整段堆栈。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * Jackson 拒绝"小数塞进整型字段"时的措辞，形如
     * {@code Cannot coerce Floating-point value (0.5) to `int` value}。
     *
     * <p>按措辞而不是异常类型判断：链上 Jackson 2 与 3 的包名不同
     * （{@code tools.jackson.databind.exc} / {@code com.fasterxml.jackson.databind.exc}），措辞一致。
     */
    private static final Pattern FLOATING_VALUE =
            Pattern.compile("Floating-point value \\((-?\\d+(?:\\.\\d+)?(?:[eE][-+]?\\d+)?)\\)");

    /** 引用链的最后一段：{@code ... UserUpdateRequest["status"]} */
    private static final Pattern LAST_FIELD = Pattern.compile("\\[\"([^\"]+)\"\\]");

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusinessException(BusinessException e) {
        log.warn("业务异常: code={}, message={}", e.getCode(), e.getMessage());
        return json(toStatus(e.getCode()), ApiResponse.error(e.getCode(), e.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Map<String, String>>> handleValidationException(MethodArgumentNotValidException e) {
        // 同一字段可能同时违反多条约束（username="" 既违反 @NotBlank 又违反 @Size），
        // 原来用 put 直接覆盖，客户端只看到最后一条，改完还得再试一次才知道另一个问题
        Map<String, String> errors = new LinkedHashMap<>();
        e.getBindingResult().getAllErrors().forEach(error -> {
            String fieldName = error instanceof FieldError fe ? fe.getField() : error.getObjectName();
            merge(errors, fieldName, error.getDefaultMessage());
        });
        log.warn("参数校验失败: {}", errors);
        return json(HttpStatus.BAD_REQUEST, ApiResponse.error(400, "参数校验失败", errors));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Map<String, String>>> handleConstraintViolationException(ConstraintViolationException e) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (ConstraintViolation<?> violation : e.getConstraintViolations()) {
            merge(errors, parameterName(violation.getPropertyPath()), violation.getMessage());
        }
        log.warn("约束校验失败: {}", errors);
        return json(HttpStatus.BAD_REQUEST, ApiResponse.error(400, "约束校验失败", errors));
    }

    /**
     * Spring Framework 6.1+ 内置的控制器方法参数校验（{@code @RequestParam @Min(1)} 这类）
     * 走的是 {@link HandlerMethodValidationException}，既不是 {@link MethodArgumentNotValidException}
     * （后者只覆盖 {@code @RequestBody}），也不一定经过 AOP 的 {@link ConstraintViolationException}。
     * 不单独接住就会落到最后的 {@code Exception} 分支，一个参数越界变成 500。
     */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiResponse<Map<String, String>>> handleHandlerMethodValidation(HandlerMethodValidationException e) {
        Map<String, String> errors = new LinkedHashMap<>();
        // Framework 7 把原来一次性的 getAllValidationResults() 拆成"参数级"和"跨参数（类级）"两组
        for (ParameterValidationResult result : e.getParameterValidationResults()) {
            String parameter = result.getMethodParameter().getParameterName();
            String key = parameter != null ? parameter : "参数";
            result.getResolvableErrors().forEach(error -> merge(errors, key, error.getDefaultMessage()));
        }
        e.getCrossParameterValidationResults()
                .forEach(error -> merge(errors, "参数", error.getDefaultMessage()));
        log.warn("方法参数校验失败: {}", errors);
        return json(HttpStatus.BAD_REQUEST, ApiResponse.error(400, "参数校验失败", errors));
    }

    /**
     * 只保留属性路径的最后一段。
     *
     * <p>Hibernate Validator 给方法参数校验报的是 {@code 方法名.参数名}（{@code listUsers.page}），
     * 而 Spring 自己的 {@code HandlerMethodValidationException} 给的是光秃秃的 {@code page}——
     * 同一个越界参数，走哪条校验路径取决于控制器上有没有 {@code @Validated}，客户端却会拿到两种 key。
     * 前端按 {@code page} 取不到消息，只能去正则匹配，所以这里统一成最后一段。
     */
    private static String parameterName(Path path) {
        String full = Objects.toString(path, "");
        int lastDot = full.lastIndexOf('.');
        return lastDot >= 0 && lastDot < full.length() - 1 ? full.substring(lastDot + 1) : full;
    }

    /** 同名字段的多条消息合并，而不是后一条盖掉前一条 */
    private static void merge(Map<String, String> errors, String key, String message) {
        errors.merge(key, Objects.toString(message, "参数不合法"), (first, second) -> first + "; " + second);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingParameterException(MissingServletRequestParameterException e) {
        log.warn("缺少请求参数: {}", e.getParameterName());
        return json(HttpStatus.BAD_REQUEST, ApiResponse.error(400, "缺少必要参数: " + e.getParameterName()));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> handleTypeMismatchException(MethodArgumentTypeMismatchException e) {
        log.warn("参数类型错误: {}={}", e.getName(), e.getValue());
        return json(HttpStatus.BAD_REQUEST, ApiResponse.error(400, "参数类型错误: " + e.getName()));
    }

    /**
     * 请求体读不出来：JSON 语法错、字段类型对不上。
     *
     * <p>补了"小数给了整数字段"这一条：{@code status} 只允许 0/1，关掉
     * {@code accept-float-as-int} 之后 {@code 0.5} 不再被静默截成 0 通过校验，
     * 但原来这里统一回"请求体格式错误，请检查 JSON 结构"——JSON 语法完全正确，
     * 客户端会去查转义和逗号。现在直接说是哪个字段、收到了什么。
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotReadable(HttpMessageNotReadableException e) {
        String reason = readableReason(e);
        log.warn("请求体不可读: {}", reason);

        Matcher floating = FLOATING_VALUE.matcher(reason);
        if (floating.find()) {
            return json(HttpStatus.BAD_REQUEST, ApiResponse.error(400,
                            "字段 " + lastFieldOf(reason) + " 只能是整数，收到小数 " + floating.group(1)));
        }
        return json(HttpStatus.BAD_REQUEST, ApiResponse.error(400, "请求体格式错误，请检查 JSON 结构"));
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

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNoResource(NoResourceFoundException e) {
        log.warn("路径不存在: {} {}", e.getHttpMethod(), e.getResourcePath());
        return json(HttpStatus.NOT_FOUND, ApiResponse.error(404, "接口不存在: " + withLeadingSlash(e.getResourcePath())));
    }

    /**
     * {@code getResourcePath()} 有没有前导斜杠取决于异常在哪里构造：DispatcherServlet 抛出来的是
     * {@code "nope"}，手工构造或换版本可能带斜杠。直接拼字符串会出现 {@code "//nope"}。
     */
    private static String withLeadingSlash(String resourcePath) {
        // 先砍掉所有前导斜杠再补一个，null 当作空串：这样不用写 if，也不会拼出 "//nope"
        return "/" + Objects.toString(resourcePath, "").replaceFirst("^/+", "");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        log.warn("请求方法不支持: {}", e.getMethod());
        return json(HttpStatus.METHOD_NOT_ALLOWED, ApiResponse.error(405, "不支持的请求方法: " + e.getMethod()));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        log.warn("Content-Type 不支持: {}", e.getContentType());
        return json(HttpStatus.UNSUPPORTED_MEDIA_TYPE, ApiResponse.error(415, "请用 application/json 提交请求体"));
    }

    /**
     * 上传超过 {@code spring.servlet.multipart.max-file-size} 上限。
     *
     * <p>这个异常由 Tomcat 在解析请求时抛出，原来没有任何分支接它，落到最后的
     * {@code Exception} 兜底：客户端传一个 11MB 的文件得到 500「系统内部错误」，
     * 看起来像服务端故障，于是原样重试、继续失败。正确语义是 413，并把上限写进 body。
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiResponse<Void>> handleUploadTooLarge(MaxUploadSizeExceededException e) {
        log.warn("上传超过大小限制: {}", e.getMessage());
        // maxUploadSize 不总是有值：请求体超 max-request-size、或嵌套解析时拿到的是 -1，
        // 直接拼进去会出现"上限 -1 字节"这种把人带偏的提示
        long limit = e.getMaxUploadSize();
        return json(HttpStatus.CONTENT_TOO_LARGE, ApiResponse.error(413, limit > 0
                        ? "上传文件超过大小限制（上限 " + limit + " 字节）"
                        : "上传文件超过大小限制"));
    }

    /**
     * multipart 请求里没有约定的文件部件（如 {@code POST /upload} 不带 {@code file}，
     * 或部件名拼成 {@code other}）。同样是"调用方传错"，原来回 500。
     */
    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingPart(MissingServletRequestPartException e) {
        log.warn("缺少 multipart 部件: {}", e.getRequestPartName());
        return json(HttpStatus.BAD_REQUEST, ApiResponse.error(400, "缺少文件参数: " + e.getRequestPartName()));
    }

    /** 请求体不是合法 multipart（边界缺失、编码错误等）。兜底成 400，别报成 500。 */
    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<ApiResponse<Void>> handleMultipart(MultipartException e) {
        log.warn("multipart 请求无法解析: {}", e.getMessage());
        return json(HttpStatus.BAD_REQUEST, ApiResponse.error(400, "上传请求格式错误，请用 multipart/form-data 提交"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleException(Exception e) {
        log.error("系统异常", e);
        return json(HttpStatus.INTERNAL_SERVER_ERROR, ApiResponse.error(500, "系统内部错误，请稍后重试"));
    }

    /**
     * 所有错误响应的唯一出口，统一带 {@code Content-Type: application/json}。
     *
     * <p>不设的话 Spring 写 body 前还要按请求的 {@code Accept} 协商一次：实测
     * {@code curl -H 'Accept: application/xml'} 打 {@code /users}、{@code /nope}、{@code DELETE /users}
     * 分别拿到 406 / 404 / 405，状态码全对但 {@code Content-Length} 都是 0——调用方只能看到状态码，
     * 连"错误码是 404 还是别的"都读不出来。错误信封的形状是本服务自己定的，不该由调用方声明决定。
     */
    private static <T> ResponseEntity<T> json(HttpStatusCode status, T body) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body);
    }

    /**
     * {@code Accept} 里没有任何服务端能产出的格式。
     *
     * <p>必须返回字节数组：协商已经失败，再返回 {@code ApiResponse} 会被协商第二次，
     * 结果还是空响应。响应头里已经有具体媒体类型时，Spring 直接拿它选转换器，不再看 {@code Accept}。
     */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<byte[]> handleNotAcceptable(HttpMediaTypeNotAcceptableException e) {
        log.warn("Accept 无法满足: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE)
                .contentType(MediaType.APPLICATION_JSON)
                .body(NOT_ACCEPTABLE_BODY);
    }

    /** 406 的响应体，预先序列化：这个位置没有可用的消息转换器。 */
    private static final byte[] NOT_ACCEPTABLE_BODY = ("{\"code\":406,\"message\":\""
            + "只支持 JSON 响应，请把 Accept 头改为 application/json\",\"data\":null}")
            .getBytes(StandardCharsets.UTF_8);

    /**
     * 把业务码转成 HTTP 状态。{@code HttpStatus.valueOf(999)} 会抛
     * {@code IllegalArgumentException}，那就从一个异常直接变成另一个异常，
     * 所以这里必须能兜底成 500。
     */
    private HttpStatusCode toStatus(int code) {
        HttpStatusCode status = HttpStatus.resolve(code);
        return status != null ? status : HttpStatus.INTERNAL_SERVER_ERROR;
    }
}