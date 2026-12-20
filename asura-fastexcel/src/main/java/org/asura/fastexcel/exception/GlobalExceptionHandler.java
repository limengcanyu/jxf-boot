package org.asura.fastexcel.exception;

import cn.idev.excel.exception.ExcelAnalysisException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Map;

/**
 * 把"文件不对/表不对"这类调用方错误和"我们自己的 bug"分开。
 *
 * <p>整改前 controller 在每个 catch 里手写 {@code body("解析失败：" + e.getMessage())}，
 * 状态码和文案各写一遍，逐个不一致。现在统一在这里定：body 与 HTTP 状态码成对出现，
 * 兜底分支只回固定文案，不把内部异常消息（含类名、路径）送给调用方。
 */
@Slf4j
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
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, Object> handleBadRequest(IllegalArgumentException e) {
        if (e instanceof ExcelImportException importError) {
            log.warn("导入参数异常：{}", importError.getMessage());
            return Map.of("code", 400, "msg", importError.getMessage());
        }
        log.warn("无法识别的导入错误：{}", e.getMessage());
        return unreadableExcelBody();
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
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, Object> handleUnreadableExcel(ExcelAnalysisException e) {
        ExcelImportException importError = findImportError(e);
        if (importError != null) {
            return handleBadRequest(importError);
        }
        log.warn("Excel 文件无法解析：{}", e.getMessage());
        return unreadableExcelBody();
    }

    private static Map<String, Object> unreadableExcelBody() {
        return Map.of("code", 400, "msg", "无法解析 Excel 文件：文件可能已损坏、被截断或加了密码保护");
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
    @ResponseStatus(HttpStatus.PAYLOAD_TOO_LARGE)
    public Map<String, Object> handleTooLarge(MaxUploadSizeExceededException e) {
        log.warn("上传文件超过大小限制", e);
        return Map.of("code", 413, "msg", "上传文件超过大小限制");
    }

    /**
     * 不是 multipart 请求却调了导入接口（例如拿 `curl -X POST` 直接打）。
     *
     * <p>这类请求抛的是 {@link MultipartException} 而不是"少传了 file"，会掉进兜底变 500；
     * {@link MaxUploadSizeExceededException} 是它的子类，上面那条更具体的分支先生效。</p>
     */
    @ExceptionHandler(MultipartException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, Object> handleNotMultipart(MultipartException e) {
        log.warn("导入请求不合法：{}", e.getMessage());
        return Map.of("code", 400, "msg", "上传请求不合法，需要 multipart/form-data：" + e.getMessage());
    }

    /** multipart 请求里少了 `file` 字段。 */
    @ExceptionHandler(MissingServletRequestPartException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, Object> handleMissingPart(MissingServletRequestPartException e) {
        log.warn("缺少上传字段：{}", e.getRequestPartName());
        return Map.of("code", 400, "msg", "缺少必要参数：" + e.getRequestPartName());
    }

    /** 方法写错：回 405 并列出支持的方法，不要报成服务故障。 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    @ResponseStatus(HttpStatus.METHOD_NOT_ALLOWED)
    public Map<String, Object> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        log.warn("请求方法不支持：{}", e.getMessage());
        return Map.of("code", 405, "msg", "请求方法不支持，该接口支持：" + e.getSupportedHttpMethods());
    }

    /**
     * 路径不存在。不单独接住就会掉进兜底变 500——"接口写错了"不是服务器故障。
     */
    @ExceptionHandler(NoResourceFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Map<String, Object> handleNotFound(NoResourceFoundException e) {
        // getResourcePath() 不带前导斜杠（api/excel/xxx），补回来免得调用方以为路径本来就这样
        String path = e.getResourcePath();
        return Map.of("code", 404, "msg", "接口不存在：" + (path.startsWith("/") ? path : "/" + path));
    }

    /**
     * 兜底：只回固定文案。收窄到 {@link RuntimeException}——Spring 的 404/405
     * 继承 {@code ServletException}，不该被遮成"服务器内部错误"。
     */
    @ExceptionHandler(RuntimeException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Map<String, Object> handleUnexpected(RuntimeException e) {
        log.error("未预期的异常", e);
        return Map.of("code", 500, "msg", "服务器内部错误，请查看服务端日志");
    }
}
