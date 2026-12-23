package org.asura.camunda.exception;

import jakarta.validation.ConstraintViolationException;
import org.asura.camunda.ErrorCode;
import org.asura.camunda.dto.ApiResponse;
import org.camunda.bpm.engine.OptimisticLockingException;
import org.camunda.bpm.engine.ProcessEngineException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Locale;
import java.util.stream.Collectors;

/**
 * 统一异常出口。原则：
 * 1. 可预期的业务异常按错误码映射 HTTP 状态，返回可读消息；
 * 2. 引擎并发冲突单独识别，便于前端提示"刷新重试"；
 * 3. 其它异常一律兜底 500，只在日志里保留堆栈，不把内部信息返回给调用方。
 *
 * <p>三处与"只处理业务异常"直接相关的写法：
 * <ul>
 *   <li>{@code @Order(HIGHEST_PRECEDENCE)}：不写会和 Boot 自带的 problemdetails 处理器抢位置，
 *       同一个 400 有时是 {@code {code,message,data}}、有时是 {@code {timestamp,status,error,path}}。</li>
 *   <li><b>不加 {@code basePackages} 限制</b>：早先写成 {@code basePackages = "org.asura.camunda.controller"}，
 *       于是"路径不存在""方法不支持"这两类在 handler 映射阶段就失败的请求压根不走这个 advice，
 *       状态码虽然是 404/405，响应体却是 Boot 默认形状，前端要写两套解析。</li>
 *   <li>404/405/415 必须显式接：{@code NoResourceFoundException}、
 *       {@code HttpRequestMethodNotSupportedException}、{@code HttpMediaTypeNotSupportedException}
 *       都是 {@code ServletException} 的子类，落到 {@code Exception} 兜底里会变成 500
 *       （实测 {@code POST /api/tasks/x/complete} 带 {@code text/plain} 就是 500「系统繁忙」）。</li>
 * </ul>
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiResponse<Void>> handleBiz(BizException ex) {
        ErrorCode code = ex.getErrorCode();
        log.warn("业务异常 code={} message={}", code.code(), ex.getMessage());
        return ResponseEntity.status(code.status()).body(ApiResponse.fail(code, ex.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleInvalid(MethodArgumentNotValidException ex) {
        String detail = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> e.getField() + " " + e.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return ResponseEntity.badRequest()
                .body(ApiResponse.fail(ErrorCode.INVALID_ARGUMENT, ErrorCode.INVALID_ARGUMENT.message() + "：" + detail));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleConstraint(ConstraintViolationException ex) {
        return ResponseEntity.badRequest()
                .body(ApiResponse.fail(ErrorCode.INVALID_ARGUMENT, ex.getMessage()));
    }

    /**
     * 少传必填的查询参数。原先落到 Exception 兜底，返回 500「系统繁忙」，
     * 调用方拿着 5xx 去查服务端，实际是自己少传了一个参数。
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingParam(MissingServletRequestParameterException ex) {
        log.warn("缺少必填参数 name={}", ex.getParameterName());
        return ResponseEntity.badRequest()
                .body(ApiResponse.fail(ErrorCode.INVALID_ARGUMENT, "缺少必填参数：" + ex.getParameterName()));
    }

    /**
     * 请求体不是合法 JSON，或字段类型与 DTO 对不上。
     * 原先落到 Exception 兜底返回 500「系统繁忙」，把"请求写错了"报成"服务端坏了"。
     * 消息里不回包名、字段路径与 byte offset——那是给攻击者的线索，对调用方也没帮助。
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotReadable(HttpMessageNotReadableException ex) {
        log.warn("请求体无法解析: {}", ex.getMostSpecificCause().getMessage());
        return ResponseEntity.badRequest()
                .body(ApiResponse.fail(ErrorCode.INVALID_ARGUMENT, "请求体格式不正确"));
    }

    /** 参数类型对不上（例如 page=abc），同样是调用方错误，按 400 返回。 */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        log.warn("参数类型不匹配 name={} value={}", ex.getName(), ex.getValue());
        return ResponseEntity.badRequest()
                .body(ApiResponse.fail(ErrorCode.INVALID_ARGUMENT, "参数格式不正确：" + ex.getName()));
    }

    /**
     * 同一任务被两个请求同时处理时，引擎抛乐观锁异常。
     * 这是并发场景下的正常结果，不应报 500。
     */
    @ExceptionHandler(OptimisticLockingException.class)
    public ResponseEntity<ApiResponse<Void>> handleOptimisticLock(OptimisticLockingException ex) {
        log.warn("引擎乐观锁冲突: {}", ex.getMessage());
        return ResponseEntity.status(ErrorCode.CONCURRENT_MODIFICATION.status())
                .body(ApiResponse.fail(ErrorCode.CONCURRENT_MODIFICATION, ErrorCode.CONCURRENT_MODIFICATION.message()));
    }

    /**
     * 引擎异常的 message 里通常带"找不到流程定义/实例"，据此降级为 4xx；
     * 其余按 500 处理，避免把 SQL/内部实现细节暴露出去。
     */
    @ExceptionHandler(ProcessEngineException.class)
    public ResponseEntity<ApiResponse<Void>> handleEngine(ProcessEngineException ex) {
        String message = ex.getMessage() == null ? "" : ex.getMessage();
        ErrorCode code = resolveEngineError(message);
        if (code == ErrorCode.ENGINE_ERROR) {
            log.error("流程引擎异常: {}", message, ex);
        } else {
            log.warn("流程引擎业务异常 code={} message={}", code.code(), message);
        }
        String body = switch (code) {
            case ENGINE_ERROR -> code.message();
            case INVALID_ARGUMENT -> "流程变量缺失或表达式无法求值：" + message;
            default -> message;
        };
        return ResponseEntity.status(code.status()).body(ApiResponse.fail(code, body));
    }

    /**
     * 把引擎文案翻译成错误码。
     *
     * <p>Camunda 7 的实际文案是 {@code Cannot find task with id x}、
     * {@code Cannot find execution with id x}，<b>不是</b> {@code ... does not exist}：
     * 早先按 "task" + "does not exist" 两个片段匹配，两条都落空，删一个不存在的实例、
     * 签收一个已被删的任务都会返回 500"流程引擎处理失败"。这里按真实文案匹配，
     * 同时保留旧片段写法，兼容不同版本与包装过的异常消息。
     */
    private ErrorCode resolveEngineError(String message) {
        String text = message.toLowerCase(Locale.ROOT);
        if (text.contains("no processes deployed with key")
                || text.contains("cannot find process definition")
                || text.contains("process definition with key")) {
            return ErrorCode.DEFINITION_NOT_FOUND;
        }
        if (text.contains("cannot find task") || (text.contains("task") && text.contains("does not exist"))) {
            return ErrorCode.TASK_NOT_FOUND;
        }
        // 启动/推进流程时表达式引用了没传的变量：是调用方少传了流程变量，不是服务端坏了。
        // 例如 BPMN 里 ${applicant}，POST /api/instances 没带 applicant 时引擎抛
        // "Unknown property used in expression: ${applicant}. Cause: Cannot resolve identifier 'applicant'"。
        if (text.contains("unknown property used in expression")) {
            return ErrorCode.INVALID_ARGUMENT;
        }
        if (text.contains("cannot find execution")
                || text.contains("cannot find process instance")
                || (text.contains("execution with id") && text.contains("does not exist"))) {
            return ErrorCode.INSTANCE_NOT_FOUND;
        }
        return ErrorCode.ENGINE_ERROR;
    }

    /** 路径不存在 */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNoResource(NoResourceFoundException ex) {
        log.warn("路径不存在 path={}", ex.getResourcePath());
        return ResponseEntity.status(ErrorCode.PATH_NOT_FOUND.status())
                .body(ApiResponse.fail(ErrorCode.PATH_NOT_FOUND, "路径不存在：/" + ex.getResourcePath()));
    }

    /** 请求方法不支持，例如拿 GET 打只接受 POST 的接口 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex) {
        log.warn("方法不支持 method={} supported={}", ex.getMethod(), ex.getSupportedHttpMethods());
        return ResponseEntity.status(ErrorCode.METHOD_NOT_ALLOWED.status())
                .body(ApiResponse.fail(ErrorCode.METHOD_NOT_ALLOWED,
                        "请求方法不支持：" + ex.getMethod() + "，该路径支持：" + ex.getSupportedHttpMethods()));
    }

    /** Content-Type 不支持，例如拿 text/plain 往 JSON 接口里发 */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException ex) {
        log.warn("Content-Type 不支持 contentType={}", ex.getContentType());
        return ResponseEntity.status(ErrorCode.UNSUPPORTED_MEDIA_TYPE.status())
                .body(ApiResponse.fail(ErrorCode.UNSUPPORTED_MEDIA_TYPE,
                        "Content-Type 不支持：" + ex.getContentType() + "，请用 application/json"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception ex) {
        log.error("未预期异常", ex);
        return ResponseEntity.status(ErrorCode.ENGINE_ERROR.status())
                .body(ApiResponse.fail(ErrorCode.ENGINE_ERROR, "系统繁忙，请稍后重试"));
    }
}
