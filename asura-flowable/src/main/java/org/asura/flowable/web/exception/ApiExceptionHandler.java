package org.asura.flowable.web.exception;

import org.asura.flowable.exception.WorkflowException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 统一异常处理，错误体走 RFC 7807（{@link ProblemDetail}）。
 *
 * <p>业务异常自己带着错误码和状态，这里不按异常类型写 switch，
 * 新增一个异常子类不需要改处理器。错误码放在 {@code properties.code}，客户端按码判断，不要按文案判断。
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(WorkflowException.class)
    public ResponseEntity<ProblemDetail> handleWorkflow(WorkflowException e) {
        log.warn("流程操作失败: code={}, message={}", e.getCode(), e.getMessage());
        return build(e, e.getStatus(), e.getMessage());
    }

    /**
     * 参数校验失败：把字段错误摊平成 {字段: 提示}，前端可以直接标红对应输入框。
     * 注意不能强转 FieldError——校验不通过的错误也可能是全局的 {@code ObjectError}。
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleValidation(MethodArgumentNotValidException e) {
        Map<String, String> errors = new LinkedHashMap<>();
        e.getBindingResult().getAllErrors().forEach(error -> {
            String field = error instanceof FieldError fieldError
                    ? fieldError.getField()
                    : error.getObjectName();
            errors.put(field, error.getDefaultMessage());
        });
        log.warn("参数校验失败: {}", errors);
        return build(null, HttpStatus.BAD_REQUEST, "参数校验失败", problem ->
                problem.setProperty("errors", errors));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> handleIllegalArgument(IllegalArgumentException e) {
        log.warn("请求参数不合法: {}", e.getMessage());
        return build(null, HttpStatus.BAD_REQUEST, e.getMessage(), problem ->
                problem.setProperty("code", "INVALID_REQUEST"));
    }

    /**
     * 缺必填参数、参数类型对不上（比如 {@code page=abc}）。
     *
     * <p>这两类原来落在最后的 {@code Exception} 兜底里，对外变成 500——调用方会当成服务故障去重试和告警，
     * 实际只是请求本身写错了。必须显式给 400。</p>
     */
    @ExceptionHandler({MissingServletRequestParameterException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ProblemDetail> handleMalformedParameter(Exception e) {
        log.warn("请求参数缺失或类型不匹配: {}", e.getMessage());
        return build(null, HttpStatus.BAD_REQUEST, e.getMessage(), problem ->
                problem.setProperty("code", "INVALID_REQUEST"));
    }

    /** 请求体不是合法 JSON、或字段类型对不上。同样不能落到 500。 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleUnreadableBody(HttpMessageNotReadableException e) {
        log.warn("请求体无法解析: {}", e.getMessage());
        return build(null, HttpStatus.BAD_REQUEST, "请求体不是合法 JSON 或字段类型不匹配", problem ->
                problem.setProperty("code", "INVALID_REQUEST"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception e) {
        log.error("未预期的异常", e);
        return build(null, HttpStatus.INTERNAL_SERVER_ERROR, "系统内部错误，请稍后重试",
                problem -> problem.setProperty("code", "INTERNAL_ERROR"));
    }

    /**
     * 路径写错、HTTP 方法不支持、Content-Type 不支持。
     *
     * <p>这三类都是客户端把请求发错了，原来全落到 {@code Exception} 兜底变成 500，
     * 调用方会当服务故障重试和告警。Spring 6.1+ 里未知路径抛的是
     * {@code NoResourceFoundException}，不显式接住它就只能是 500。
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ProblemDetail> handleNoResource(NoResourceFoundException e) {
        log.warn("接口不存在: {}", e.getResourcePath());
        return build(null, HttpStatus.NOT_FOUND, "接口不存在: /" + e.getResourcePath(),
                problem -> problem.setProperty("code", "API_NOT_FOUND"));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        log.warn("请求方法不支持: {}", e.getMessage());
        return build(null, HttpStatus.METHOD_NOT_ALLOWED, "不支持 " + e.getMethod() + " 方法",
                problem -> problem.setProperty("code", "METHOD_NOT_ALLOWED"));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        log.warn("请求内容类型不支持: {}", e.getContentType());
        return build(null, HttpStatus.UNSUPPORTED_MEDIA_TYPE, "不支持的内容类型: " + e.getContentType(),
                problem -> problem.setProperty("code", "UNSUPPORTED_MEDIA_TYPE"));
    }

    private ResponseEntity<ProblemDetail> build(WorkflowException source, HttpStatus status, String detail) {
        return build(source, status, detail, problem -> {
        });
    }

    private ResponseEntity<ProblemDetail> build(WorkflowException source,
                                                HttpStatus status,
                                                String detail,
                                                java.util.function.Consumer<ProblemDetail> customizer) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(status.getReasonPhrase());
        if (source != null) {
            problem.setProperty("code", source.getCode());
        }
        customizer.accept(problem);
        return ResponseEntity.status(status)
                .header(HttpHeaders.CONTENT_TYPE, "application/problem+json")
                .body(problem);
    }
}