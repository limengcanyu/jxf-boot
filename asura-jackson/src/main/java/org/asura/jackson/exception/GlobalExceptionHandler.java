package org.asura.jackson.exception;

import org.asura.jackson.dto.ApiErrorResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 报文读不出来时给出可读的 400；框架抛的 404/405/406/415 也收进同一套 {@link ApiErrorResponse}。
 *
 * <p>不处理时 Jackson 的原始消息会把这些东西一路带给调用方：完全限定类名
 * （{@code org.asura.jackson.dto.Person["date"]}）、字节偏移、{@code StreamReadFeature} 之类的内部开关名；
 * 请求体为空时甚至会把 controller 的完整方法签名（含包名和参数类型）打在 message 里。
 * 这些对排查没用，对外则是实现细节泄露。</p>
 *
 * <p>这里不拦 {@code Exception}：真正的问题该继续是 500。但"没拦 Exception"不等于"只拦 400"——
 * 404/405/406/415 没人接时落到 Spring 默认响应 {@code {timestamp,status,error,path}}，
 * 与这里的 {@code {error,message}} 是两套形状、{@code error} 还是英文原因短语
 * （{@code Not Found} / {@code Method Not Allowed} / {@code Unsupported Media Type}）。
 * 前端按 {@code error} 判类型就得维护两套映射，所以逐条显式接住。</p>
 *
 * <p>400 的 message 保留 Jackson 原话（本模块就是"两套栈行为对照"的样例，注释里写的期望格式
 * 就是靠这句话传达的），只剥掉实现细节；404/405/406/415 这四条是我们自己的话。</p>
 *
 * <p>类上必须有 {@code @Order(HIGHEST_PRECEDENCE)}：Boot 自带的 {@code ProblemDetailsExceptionHandler}
 * 也处理这几条，优先级不定就会时中时不中。</p>
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** " at [Source: ...]" 起的所有内容，含其后的解析位置与引用链 */
    private static final Pattern SOURCE_LOCATION = Pattern.compile("\\s*at \\[Source:.*$", Pattern.DOTALL);

    /** Jackson 把根因包在 "(error: ...)" 里，外面的描述是重复的 */
    private static final Pattern WRAPPED_ERROR = Pattern.compile("^.*?\\(error: (.*)\\)$", Pattern.DOTALL);

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleNotReadable(HttpMessageNotReadableException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiErrorResponse("bad-request", readableReason(e)));
    }

    /** 路径不存在：要说清是哪个路径，而不是只回一个英文 Not Found */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNotFound(NoResourceFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ApiErrorResponse("not-found", "资源不存在：" + path(e)));
    }

    /** 方法不对：路径存在但这个动词没映射，要说清支持哪些 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(new ApiErrorResponse("method-not-allowed",
                        "请求方法不支持：" + e.getMethod() + "，该路径支持：" + describe(supportedMethods(e))));
    }

    /** Content-Type 不对：真实端口只有 {@code POST /http/person} 打得出这一条，其余路径没有请求体 */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        String supported = e.getSupportedMediaTypes().isEmpty()
                ? "未知" : e.getSupportedMediaTypes().toString();
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                .body(new ApiErrorResponse("unsupported-media-type",
                        "Content-Type 不支持：" + e.getContentType() + "，该路径支持：" + supported));
    }

    /**
     * Accept 满足不了：406。
     *
     * <p>{@code /mapper/person} 只产出 {@code text/plain}，客户端若只收 {@code application/json}，
     * 而错误响应本身是 JSON——协商会二次失败，实测 body 直接是空的，调用方只看到 406 却不知道原因。
     * 返回 {@code byte[]} 可以绕开这一点：字节数组能被任何媒体类型写出，body 一定有内容。
     * JSON 手写是因为消息里只有类型名，没有引号需要转义。</p>
     */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<byte[]> handleNotAcceptable(HttpMediaTypeNotAcceptableException e) {
        String provided = e.getSupportedMediaTypes().isEmpty()
                ? "未知" : e.getSupportedMediaTypes().toString();
        String json = "{\"error\":\"not-acceptable\",\"message\":\"Accept 无法满足：该路径只提供 "
                + provided + "\"}";
        return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE)
                .contentType(MediaType.APPLICATION_JSON)
                .body(json.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 路径照原样带出。
     *
     * <p>{@code getResourcePath()} 里有没有前导斜杠取决于构造时传了什么：真端口抛出来的带
     * {@code /api/jackson/nope}，而按 {@code resourcePath} 语义传裸路径的地方不带。
     * 一律补斜杠会拼出 {@code //api/jackson/nope}，所以先看有没有再决定。
     * 拿不到时给"该路径"，不能拼出"资源不存在：null"。</p>
     */
    private static String path(NoResourceFoundException e) {
        String resourcePath = e.getResourcePath();
        if (resourcePath == null || resourcePath.isBlank()) {
            return "该路径";
        }
        return resourcePath.startsWith("/") ? resourcePath : "/" + resourcePath;
    }

    private static List<String> supportedMethods(HttpRequestMethodNotSupportedException e) {
        return e.getSupportedHttpMethods() == null ? List.of()
                : e.getSupportedHttpMethods().stream().map(HttpMethod::name).toList();
    }

    private static String describe(List<String> methods) {
        return methods.isEmpty() ? "未知" : String.join(", ", methods);
    }

    private static String readableReason(HttpMessageNotReadableException e) {
        // getMostSpecificCause() 不会返回 null：没有 cause 时它返回异常自身（NestedExceptionUtils）
        String message = e.getMostSpecificCause().getMessage();
        if (message == null || message.isBlank()) {
            return "请求体不能为空或格式不合法";
        }
        if (message.startsWith("Required request body is missing")) {
            return "请求体不能为空";
        }

        String cleaned = SOURCE_LOCATION.matcher(message).replaceAll("");
        cleaned = WRAPPED_ERROR.matcher(cleaned).replaceAll("$1");
        cleaned = cleaned.trim();
        return cleaned.isEmpty() ? "报文格式不合法" : cleaned;
    }
}