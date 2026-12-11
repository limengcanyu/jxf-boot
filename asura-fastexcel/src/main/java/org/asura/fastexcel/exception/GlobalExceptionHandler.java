package org.asura.fastexcel.exception;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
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

    /** 上传、模板、校验类错误：都是调用方改一改就能解决的 */
    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, Object> handleBadRequest(IllegalArgumentException e) {
        log.warn("导入参数异常：{}", e.getMessage());
        return Map.of("code", 400, "msg", e.getMessage());
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    @ResponseStatus(HttpStatus.PAYLOAD_TOO_LARGE)
    public Map<String, Object> handleTooLarge(MaxUploadSizeExceededException e) {
        log.warn("上传文件超过大小限制", e);
        return Map.of("code", 413, "msg", "上传文件超过大小限制");
    }

    /**
     * 路径不存在。不单独接住就会掉进兜底变 500——"接口写错了"不是服务器故障。
     */
    @ExceptionHandler(NoResourceFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Map<String, Object> handleNotFound(NoResourceFoundException e) {
        return Map.of("code", 404, "msg", "接口不存在：" + e.getResourcePath());
    }

    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Map<String, Object> handleUnexpected(Exception e) {
        log.error("未预期的异常", e);
        return Map.of("code", 500, "msg", "服务器内部错误，请查看服务端日志");
    }
}
