package org.asura.code.executor.exception;

import lombok.extern.slf4j.Slf4j;
import org.asura.code.executor.dto.ResultDTO;
import org.springframework.http.HttpStatus;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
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

    /**
     * 缺必填参数。
     *
     * <p>不单独接住会掉进兜底变 500：`POST /api/java/execute/code` 不带 `javaCode`，
     * 调用方看到"系统内部错误 + requestId"，运维去翻日志才发现是自己传错了参数。</p>
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ResultDTO<Void> handleMissingParameter(MissingServletRequestParameterException e) {
        log.warn("缺少请求参数：{}", e.getParameterName());
        return ResultDTO.of(400, "缺少必要参数：" + e.getParameterName(), null);
    }

    /** 方法写错：404/405 属于调用方改 URL 就能解决的事，不该报成服务故障。 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    @ResponseStatus(HttpStatus.METHOD_NOT_ALLOWED)
    public ResultDTO<Void> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        log.warn("请求方法不支持：{}", e.getMessage());
        return ResultDTO.of(405, "请求方法不支持，该接口支持：" + e.getSupportedHttpMethods(), null);
    }

    /**
     * 不是 multipart 请求却调了上传接口（例如拿 `curl -X POST` 直接打 `/upload`）。
     *
     * <p>这类请求抛的是 {@link MultipartException} 而不是"缺参数"，会掉进兜底变 500。
     * 注意 {@link MaxUploadSizeExceededException} 是它的子类，上面那条更具体的分支先生效。</p>
     */
    @ExceptionHandler(MultipartException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ResultDTO<Void> handleNotMultipart(MultipartException e) {
        log.warn("上传请求不合法：{}", e.getMessage());
        return ResultDTO.of(400, "上传请求不合法，需要 multipart/form-data：" + e.getMessage(), null);
    }

    /** multipart 请求里少了指定的 part（例如 `file` 字段没带）。 */
    @ExceptionHandler(MissingServletRequestPartException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ResultDTO<Void> handleMissingPart(MissingServletRequestPartException e) {
        log.warn("缺少上传字段：{}", e.getRequestPartName());
        return ResultDTO.of(400, "缺少必要参数：" + e.getRequestPartName(), null);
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
        // getResourcePath() 返回的是去掉前导斜杠的形态（api/java/execute/code），
        // 直接拼给调用方会让人以为路径本来就长这样，这里补回来
        String path = e.getResourcePath();
        return ResultDTO.of(404, "接口不存在或未开启：" + (path.startsWith("/") ? path : "/" + path), null);
    }

    /**
     * 兜底：只回 requestId，不回异常消息。
     *
     * <p>收窄到 {@link RuntimeException}：Spring 的 404/405（继承 {@code ServletException}）
     * 不该被遮成"服务故障"，它们各自有专门的分支。</p>
     */
    @ExceptionHandler(RuntimeException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public ResultDTO<Void> handleException(RuntimeException e) {
        String requestId = UUID.randomUUID().toString().replace("-", "");
        log.error("系统异常 requestId={}", requestId, e);
        return new ResultDTO<>(500, "系统内部错误，请凭 requestId 反馈给维护人员",
                null, requestId, System.currentTimeMillis());
    }
}