package org.asura.fastexcel.exception;

import cn.idev.excel.exception.ExcelAnalysisException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * 把"文件不对/表不对"这类调用方错误和"我们自己的 bug"分开，并且**所有错误都回同一套 JSON**
 * （{@code {"code":400,"msg":"…"}}）——包括框架自己抛的 404/405/406/415。
 *
 * <p>整改前 controller 在每个 catch 里手写 {@code body("解析失败：" + e.getMessage())}，
 * 状态码和文案各写一遍，逐个不一致。现在统一在这里定：body 与 HTTP 状态码成对出现，
 * 兜底分支只回固定文案，不把内部异常消息（含类名、路径）送给调用方。
 *
 * <p>两个容易踩的点，都来自实测：
 * <ol>
 *   <li>类上必须 {@code @Order(HIGHEST_PRECEDENCE)}。Boot 自带 {@code ProblemDetailsExceptionHandler}
 *       也处理框架异常，不指定顺序时谁先接住是不确定的。</li>
 *   <li>错误体必须 {@code byte[]} + 显式 {@code application/json}。返回 {@code Map} 时错误响应
 *       自己还要走一遍内容协商：{@code Accept: application/xml} 打 405 拿到的是**空 body**，
 *       {@code Accept: text/html} 打未知路径拿到的是 Boot 的 Whitelabel HTML 页——
 *       错误信封本身发不出去，比没有信封更糟。字节数组配显式 Content-Type 不再协商。</li>
 * </ol>
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * 上传、模板、校验类错误：都是调用方改一改就能解决的，消息原样回显。
     *
     * <p>只回显 {@link ExcelImportException}：POI 的 {@code UnsupportedFileFormatException}
     * （"No valid entries or contents found, this is not a valid OOXML…"）与
     * {@code EmptyFileException} 同样继承 {@link IllegalArgumentException}，消息是英文内部描述，
     * 回给用户等于把解析器的实现细节端出去。
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<byte[]> handleBadRequest(IllegalArgumentException e) {
        if (e instanceof ExcelImportException importError) {
            log.warn("导入参数异常：{}", importError.getMessage());
            return error(HttpStatus.BAD_REQUEST, importError.getMessage());
        }
        log.warn("无法识别的导入错误：{}", e.getMessage());
        return unreadableExcel();
    }

    /**
     * 文件本身读不了：截断、损坏、加密的 xlsx，或者根本不是 Excel。
     *
     * <p>原来这类异常落到兜底分支变成 500「服务器内部错误，请查看服务端日志」——责任在调用方的
     * 文件，提示却在说"服务端坏了"，用户既不会想到重传文件，运维也会去翻不存在的服务端日志。
     * 这里单独接住并回 400；如果是解析过程中我们自己抛的 {@link ExcelImportException}
     * （缺固定列、单元格数字不合法…）被 FastExcel 包了一层，就把原始消息原样透出。
     * 注意只能认 {@link ExcelImportException}：POI 的 {@code UnsupportedFileFormatException}
     * 也是 {@link IllegalArgumentException}，按父类型认会把 "No valid entries or contents found…"
     * 这种英文内部描述直接回给用户。
     */
    @ExceptionHandler(ExcelAnalysisException.class)
    public ResponseEntity<byte[]> handleUnreadableExcel(ExcelAnalysisException e) {
        ExcelImportException importError = findImportError(e);
        if (importError != null) {
            return error(HttpStatus.BAD_REQUEST, importError.getMessage());
        }
        log.warn("Excel 文件无法解析：{}", e.getMessage());
        return unreadableExcel();
    }

    private static ResponseEntity<byte[]> unreadableExcel() {
        return error(HttpStatus.BAD_REQUEST, "无法解析 Excel 文件：文件可能已损坏、被截断或加了密码保护");
    }

    private static ExcelImportException findImportError(Throwable throwable) {
        for (Throwable cause = throwable.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof ExcelImportException importError) {
                return importError;
            }
        }
        return null;
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<byte[]> handleTooLarge(MaxUploadSizeExceededException e) {
        log.warn("上传文件超过大小限制", e);
        // Spring 7 把 PAYLOAD_TOO_LARGE 改名为 CONTENT_TOO_LARGE（状态码仍是 413）
        return error(HttpStatus.CONTENT_TOO_LARGE, "上传文件超过大小限制");
    }

    /**
     * 请求体不是 multipart 却调了导入接口（例如 {@code curl -X POST -H 'Content-Type: application/json'}）。
     *
     * <p>整改前一律回 400，文案还拼上了框架原文
     * "上传请求不合法，需要 multipart/form-data：Current request is not a multipart request"——
     * 状态码不对，还把英文内部消息端给了调用方。按 RFC 9110，**请求体格式不被接口接受是 415**；
     * 只有"确实是 multipart 但 body 解析不了"（boundary 断了、上传中途被截断）才是 400。
     * 这两种情况调用方要做的动作不同：换请求头 vs 重发完整请求体。
     */
    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<byte[]> handleNotMultipart(MultipartException e, HttpServletRequest request) {
        String declared = declaredMediaType(request.getContentType());
        if (declared == null) {
            log.warn("导入接口收到没有 Content-Type 的请求");
            return error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "该接口只接受 multipart/form-data（含 file 字段），请求没有指定 Content-Type");
        }
        if (!declared.startsWith("multipart/")) {
            log.warn("导入接口收到 {} 请求", declared);
            return error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "该接口只接受 multipart/form-data（含 file 字段），收到的是：" + declared);
        }
        log.warn("multipart 请求体无法解析：{}", e.getMessage());
        return error(HttpStatus.BAD_REQUEST,
                "multipart 请求体无法解析：请检查 boundary 是否完整、文件是否在上传途中被截断");
    }

    /**
     * 带 {@code consumes} 的接口被喂了别的类型。
     *
     * <p>导入接口的 multipart 解析在映射阶段就更早失败（走上面的 {@link MultipartException}），
     * 所以这条今天多半轮不到；留着是因为一旦有接口声明 {@code consumes = application/json}，
     * 不接它就会回 Boot 默认体，形状又和这里不一样。
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<byte[]> handleUnsupportedMediaType(HttpMediaTypeNotSupportedException e) {
        String supported = e.getSupportedMediaTypes().toString();
        log.warn("请求体类型不支持：{}，该接口只接受：{}", e.getContentType(), supported);
        return error(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "请求体类型不支持：" + e.getContentType() + "，该接口只接受：" + supported);
    }

    /** multipart 请求里少了 `file` 字段。 */
    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<byte[]> handleMissingPart(MissingServletRequestPartException e) {
        log.warn("缺少上传字段：{}", e.getRequestPartName());
        return error(HttpStatus.BAD_REQUEST, "缺少必要参数：" + e.getRequestPartName());
    }

    /** 方法写错：回 405 并列出支持的方法，不要报成服务故障。 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<byte[]> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        log.warn("请求方法不支持：{}", e.getMessage());
        return error(HttpStatus.METHOD_NOT_ALLOWED,
                "请求方法不支持，该接口支持：" + e.getSupportedHttpMethods());
    }

    /** 路径不存在。不单独接住就会掉进兜底变 500——"接口写错了"不是服务器故障。 */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<byte[]> handleNotFound(NoResourceFoundException e) {
        // getResourcePath() 不带前导斜杠（api/excel/xxx），补回来免得调用方以为路径本来就这样
        String path = e.getResourcePath();
        return error(HttpStatus.NOT_FOUND, "接口不存在：" + (path.startsWith("/") ? path : "/" + path));
    }

    /**
     * Accept 满足不了：406。
     *
     * <p>这个模块唯一的 JSON 接口是导入，客户端若只收 {@code application/xml}，上传成功也写不出去，
     * 抛的正是这条异常；不接它就会掉进兜底变成 500 + 空 body，调用方会以为服务挂了。
     * 这里直接告诉它这个接口能产出什么。
     */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<byte[]> handleNotAcceptable(HttpMediaTypeNotAcceptableException e) {
        String produced = e.getSupportedMediaTypes().isEmpty()
                ? "未知" : e.getSupportedMediaTypes().toString();
        log.warn("Accept 无法满足，该路径只产出：{}", produced);
        return error(HttpStatus.NOT_ACCEPTABLE, "Accept 无法满足：该路径只产出 " + produced);
    }

    /**
     * 兜底：只回固定文案。收窄到 {@link RuntimeException}——Spring 的 404/405
     * 继承 {@code ServletException}，不该被遮成"服务器内部错误"。
     */
    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<byte[]> handleUnexpected(RuntimeException e) {
        log.error("未预期的异常", e);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "服务器内部错误，请查看服务端日志");
    }

    /** {@code multipart/form-data; boundary=xxx} → {@code multipart/form-data}；没带 Content-Type 时回 null。 */
    private static String declaredMediaType(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return null;
        }
        int semicolon = contentType.indexOf(';');
        String mediaType = semicolon < 0 ? contentType : contentType.substring(0, semicolon);
        return mediaType.trim().toLowerCase(Locale.ROOT);
    }

    private static ResponseEntity<byte[]> error(HttpStatus status, String message) {
        String json = "{\"code\":" + status.value() + ",\"msg\":\"" + escapeJson(message) + "\"}";
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(json.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 手写 JSON 的转义。消息里会带调用方给的文件名（{@code a"b.xlsx} 这种），
     * 不转义就会拼出坏 JSON，前端拿到的是一句 "Unexpected character"。
     */
    static String escapeJson(String raw) {
        if (raw == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(raw.length() + 16);
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }
}