package org.asura.knife4j.exception;

import org.asura.knife4j.dto.ApiResult;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 统一异常出口。
 *
 * <p>整改前没有 handler，500 直接回 Boot 默认体（{@code timestamp/status/error/path}），
 * 和业务响应的 {@code ApiResult} 是两套结构；路径写错时也拿不到一句人话。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResult<Void>> handleBusiness(BusinessException e) {
        return ResponseEntity.status(e.getStatus())
                .body(ApiResult.fail(e.getStatus().value(), e.getMessage()));
    }

    /**
     * 字段校验失败。
     *
     * <p>把所有出错字段都列出来，不只报第一个：两个字段都空时只回「name 不能为空」，
     * 调用方改完重提又被打回「tel 不能为空」，一来一回两次。
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResult<Void>> handleInvalid(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + " " + error.getDefaultMessage())
                .collect(Collectors.joining("；"));
        return ResponseEntity.badRequest()
                .body(ApiResult.fail(400, message.isEmpty() ? "请求参数不合法" : message));
    }

    /**
     * 参数类型对不上（{@code ?page=abc}、{@code /path/abc} 要 Long）。
     *
     * <p>不接的话这类"调用方填错"会落进兜底的 500：前端看到「服务器内部错误」以为服务挂了，
     * 服务端日志里则是一堆本不该报警的堆栈。
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResult<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        StringBuilder message = new StringBuilder()
                .append("参数 ").append(e.getName())
                .append(" 的值 [").append(e.getValue()).append("] 类型不合法");
        if (e.getRequiredType() != null) {
            message.append("，期望类型 ").append(e.getRequiredType().getSimpleName());
        }
        return ResponseEntity.badRequest().body(ApiResult.fail(400, message.toString()));
    }

    /** 必填参数没传（如 {@code /query} 不带 keyword）。同样是调用方的错，不能算 500。 */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResult<Void>> handleMissingParameter(MissingServletRequestParameterException e) {
        return ResponseEntity.badRequest()
                .body(ApiResult.fail(400, "缺少必填参数: " + e.getParameterName()));
    }

    /** 必填请求头没传（如 {@code /api/test/header} 不带 {@code X-Client-Id}）。也是调用方的错。 */
    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ApiResult<Void>> handleMissingHeader(MissingRequestHeaderException e) {
        return ResponseEntity.badRequest()
                .body(ApiResult.fail(400, "缺少请求头: " + e.getHeaderName()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResult<Void>> handleUnreadable(HttpMessageNotReadableException e) {
        return ResponseEntity.badRequest().body(ApiResult.fail(400, "请求体格式不正确"));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResult<Void>> handleNoResource(NoResourceFoundException e) {
        // getResourcePath() 返回的是去掉前导斜杠的路径（api/not-exists），拼回去才是调用方能直接用的写法
        String path = e.getResourcePath();
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiResult.fail(404, "接口不存在: " + (path.startsWith("/") ? path : "/" + path)));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResult<Void>> handleMethod(HttpRequestMethodNotSupportedException e) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(ApiResult.fail(405, "不支持 " + e.getMethod() + " 方法"));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResult<Void>> handleMediaType(HttpMediaTypeNotSupportedException e) {
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                .body(ApiResult.fail(415, "不支持的内容类型: " + e.getContentType()));
    }

    /**
     * {@code Accept} 满足不了。
     *
     * <p>不显式指定 {@code Content-Type: application/json} 的话，Spring 会按客户端的 {@code Accept}
     * 去协商这个错误响应本身——协商再次失败，最终回一个**空体**的 406，前端拿到的既不是
     * {@code ApiResult} 也没有任何提示。
     */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<ApiResult<Void>> handleNotAcceptable(HttpMediaTypeNotAcceptableException e) {
        return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE)
                .contentType(MediaType.APPLICATION_JSON)
                .body(ApiResult.fail(406, "Accept 无法满足：该路径只提供 application/json"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResult<Void>> handleOther(Exception e) {
        log.error("未预期异常", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResult.fail(500, "服务器内部错误"));
    }
}