package org.asura.code.executor.exception;

import lombok.extern.slf4j.Slf4j;
import org.asura.code.executor.dto.ResultDTO;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.UUID;

/**
 * 全局异常处理器。
 *
 * <p>这里每一类异常都要同时定两件事：响应体里的业务码，以及 HTTP 状态码。
 * 原来只有 {@code handleException} 标了状态码，其余全走 200；
 * 而兜底那个又把 {@code e.getMessage()} 原样回给调用方，等于把内部实现细节
 * （类名、SQL、文件路径）送给外部。现在兜底只回一个 requestId，
 * 具体堆栈留在日志里。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * 业务异常：业务码自己带，HTTP 仍是 200，调用方看 body 的 code 分支
     */
    @ExceptionHandler(BusinessException.class)
    public ResultDTO<Void> handleBusinessException(BusinessException e) {
        log.warn("业务异常：{}", e.getMessage());
        return ResultDTO.of(e.getCode(), e.getMessage(), null);
    }

    @ExceptionHandler(SecurityException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public ResultDTO<Void> handleSecurityException(SecurityException e) {
        log.warn("安全异常：{}", e.getMessage());
        return ResultDTO.of(403, e.getMessage(), null);
    }

    /**
     * 上传超限。原来固定写"1MB"，而真正的上限在 {@code spring.servlet.multipart}，改配置文案就对不上
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    @ResponseStatus(HttpStatus.PAYLOAD_TOO_LARGE)
    public ResultDTO<Void> handleMaxUploadSizeExceededException(MaxUploadSizeExceededException e) {
        log.warn("文件大小超限：{}", e.getMessage());
        return ResultDTO.of(413, "上传文件超过大小限制", null);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ResultDTO<Void> handleIllegalArgumentException(IllegalArgumentException e) {
        log.warn("参数异常：{}", e.getMessage());
        return ResultDTO.of(400, e.getMessage(), null);
    }

    /**
     * 路径不存在。
     *
     * <p>这条分支不能少：执行接口挂了 {@code @ConditionalOnProperty}，开关关闭时
     * 这个路径压根没有映射，Spring 会抛 {@link NoResourceFoundException}（找静态资源失败了）。
     * 不单独接住，就会掉进下面的兜底变 500，正常"未开启"被报成服务器故障。
     */
    @ExceptionHandler(NoResourceFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ResultDTO<Void> handleNotFound(NoResourceFoundException e) {
        log.debug("路径不存在：{}", e.getResourcePath());
        return ResultDTO.of(404, "接口不存在或未开启：" + e.getResourcePath(), null);
    }

    /**
     * 兜底：只回 requestId，不回异常消息
     */
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public ResultDTO<Void> handleException(Exception e) {
        String requestId = UUID.randomUUID().toString().replace("-", "");
        log.error("系统异常 requestId={}", requestId, e);
        return new ResultDTO<>(500, "系统内部错误，请凭 requestId 反馈给维护人员",
                null, requestId, System.currentTimeMillis());
    }
}