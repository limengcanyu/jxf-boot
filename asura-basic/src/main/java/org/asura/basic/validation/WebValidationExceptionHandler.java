package org.asura.basic.validation;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.asura.basic.dto.ApiResult;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.stream.Collectors;

/**
 * 校验失败与请求错误的统一出口。
 *
 * <p>整改前三个 {@code @ExceptionHandler} 都返回 {@code String}：HTTP 状态码恒为 200，
 * body 是纯文本 {@code 名称不能为空；年龄不能为空}。调用方只能靠字符串判断成败，
 * 和仓库其他模块的 {@code {"code","msg"}} 也不一致。现在统一成 {@link ApiResult}，
 * 并让 body 里的 {@code code} 与 HTTP 状态码成对出现。
 */
@Slf4j
@RestControllerAdvice
public class WebValidationExceptionHandler {

    /** {@code @Valid @RequestBody} 校验失败 */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResult<Void>> handleMethodArgumentNotValid(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getAllErrors().stream()
                .map(ObjectError::getDefaultMessage)
                .collect(Collectors.joining("；"));
        return ResponseEntity.badRequest().body(ApiResult.fail(400, message));
    }

    /** 表单/查询参数绑定到对象后校验失败 */
    @ExceptionHandler(BindException.class)
    public ResponseEntity<ApiResult<Void>> handleBind(BindException e) {
        String message = e.getBindingResult().getAllErrors().stream()
                .map(ObjectError::getDefaultMessage)
                .collect(Collectors.joining("；"));
        return ResponseEntity.badRequest().body(ApiResult.fail(400, message));
    }

    /** 方法参数上的约束（{@code @RequestParam @Min(1)} 这类）校验失败 */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResult<Void>> handleConstraintViolation(ConstraintViolationException e) {
        String message = e.getConstraintViolations().stream()
                .map(ConstraintViolation::getMessage)
                .collect(Collectors.joining("；"));
        return ResponseEntity.badRequest().body(ApiResult.fail(400, message));
    }

    /** body 不是合法 JSON、或字段类型对不上 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResult<Void>> handleNotReadable(HttpMessageNotReadableException e) {
        // 异常消息里有原始报文的片段和 Jackson 的类名，不给调用方看
        log.warn("请求体无法解析：{}", e.getMessage());
        return ResponseEntity.badRequest().body(ApiResult.fail(400, "请求体格式不正确，需要合法的 JSON"));
    }

    /**
     * 缺少必填的请求参数，例如 {@code /aop/compute} 只传了 {@code tenantId}。
     * <p>
     * 这类异常不显式接住会落到下面的 {@code Exception} 兜底，变成 500"服务器内部错误"，
     * 调用方会当服务故障去重试和告警 —— 实际只是请求写错了。
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResult<Void>> handleMissingParameter(MissingServletRequestParameterException e) {
        return ResponseEntity.badRequest()
                .body(ApiResult.fail(400, "缺少必填参数：" + e.getParameterName()));
    }

    /** 参数类型对不上，例如 {@code ?page=abc} 要求 int */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResult<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        return ResponseEntity.badRequest()
                .body(ApiResult.fail(400, "参数格式不正确：" + e.getName()));
    }

    /** 路径不存在。不单独接住会被兜底处理器吞成 500 */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResult<Void>> handleNotFound(NoResourceFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiResult.fail(404, "接口不存在：" + e.getResourcePath()));
    }

    /** 兜底：只回固定文案，堆栈留日志 */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResult<Void>> handleOthers(Exception e) {
        log.error("请求处理失败", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResult.fail(500, "服务器内部错误"));
    }
}
