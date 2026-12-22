package org.asura.database.web;

import org.asura.database.exception.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import tools.jackson.databind.DatabindException;

/**
 * 统一错误体（RFC 9457 ProblemDetail）：404 / 409 走业务异常，400 带上字段级错误。
 *
 * <p>数据完整性错误在这里被拆成两种，因为它们的责任方不同：唯一键冲突是「资源已存在」（409，
 * 换一个值就行），其它完整性错误（超长、非空、CHECK）是「你给的值本身不合规」（400）。
 * 原来两者都回 409「数据冲突，请检查唯一字段」——31 个字符的姓名被说成"邮箱重复"，
 * 调用方照着提示去改邮箱，永远改不对。
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ProblemDetail handleApiException(ApiException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(exception.getStatus(), exception.getMessage());
        problem.setTitle(titleOf(exception.getStatus()));
        return problem;
    }

    /**
     * 唯一键冲突：并发下"先查后写"的两个线程可能同时通过存在性检查，最终由数据库的唯一索引拦下来。
     * 这是"资源已存在"，回 409。
     */
    @ExceptionHandler(DuplicateKeyException.class)
    public ProblemDetail handleDuplicateKey(DuplicateKeyException exception) {
        log.warn("唯一键冲突：{}", exception.getMostSpecificCause().getMessage());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(409),
                "数据冲突：email 已存在，请换一个邮箱");
        problem.setTitle("数据冲突");
        return problem;
    }

    /**
     * 其它完整性错误：字段超长、非空约束、取值越界。数据访问层（JDBC / JPA / jOOQ）把它们都翻成
     * {@code DataIntegrityViolationException}，而 r2dbc-mysql 对 {@code 22001}（超长）给的是
     * {@code DataAccessResourceFailureException}——所以这一层只能兜住阻塞侧，响应式侧靠请求体校验先挡。
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail handleDataIntegrityViolation(DataIntegrityViolationException exception) {
        log.warn("完整性约束不满足：{}", exception.getMostSpecificCause().getMessage());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(400),
                "字段值不合法：长度超出或违反约束，请检查 name（最长 30）与 email（最长 120）");
        problem.setTitle("请求参数不合法");
        return problem;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleIllegalArgument(IllegalArgumentException exception) {
        String detail = exception.getMessage() == null || exception.getMessage().isBlank()
                ? "请求参数不合法"
                : exception.getMessage();
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(400), detail);
        problem.setTitle("请求参数不合法");
        return problem;
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception exception) {
        log.error("未预期的异常", exception);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(500), "服务内部错误");
        problem.setTitle("服务端错误");
        return problem;
    }

    /**
     * 框架自己抛的 4xx（路径没匹配、方法不支持、媒体类型不支持/不可接受、路径变量类型不对）也走同一套文案。
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception exception, Object body, HttpHeaders headers,
            HttpStatusCode statusCode, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(statusCode, detailOf(exception, statusCode));
        problem.setTitle(titleOf(exception, statusCode));
        return ResponseEntity.status(statusCode).headers(headers).body(problem);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "请求参数校验失败");
        problem.setTitle("参数校验失败");
        exception.getBindingResult().getFieldErrors()
                .forEach(error -> problem.setProperty(error.getField(), error.getDefaultMessage()));
        return ResponseEntity.status(status).body(problem);
    }

    /**
     * 请求体读不出来：JSON 语法错、或字段类型不匹配。父类默认只回 {@code "Failed to read request"}，
     * 调用方看不出错在哪个字段；Jackson 的异常里带着字段路径，取出来平铺成顶层属性。
     */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "请求体无法解析，请检查 JSON 格式与字段类型");
        problem.setTitle("请求体格式错误");
        String field = fieldPathOf(exception);
        if (!field.isEmpty()) {
            problem.setProperty(field, "字段类型不合法");
        }
        return ResponseEntity.status(status).headers(headers).body(problem);
    }

    private static String titleOf(HttpStatusCode statusCode) {
        return titleOf(null, statusCode);
    }

    private static String titleOf(Exception exception, HttpStatusCode statusCode) {
        if (exception instanceof MethodArgumentTypeMismatchException) {
            return "请求参数不合法";
        }
        return switch (statusCode.value()) {
            case 400 -> "请求参数不合法";
            case 404 -> "资源不存在";
            case 405 -> "请求方法不支持";
            case 406 -> "无法满足 Accept";
            case 409 -> "数据冲突";
            case 415 -> "Content-Type 不支持";
            default -> statusCode.is5xxServerError() ? "服务端错误" : "请求无法完成";
        };
    }

    private static String detailOf(Exception exception, HttpStatusCode statusCode) {
        if (exception instanceof MethodArgumentTypeMismatchException mismatch) {
            return "参数 " + mismatch.getName() + " 的值 [" + mismatch.getValue() + "] 类型不合法";
        }
        if (exception instanceof NoResourceFoundException notFound) {
            String path = notFound.getResourcePath();
            return "资源不存在：" + (path.startsWith("/") ? path : "/" + path);
        }
        if (exception instanceof HttpRequestMethodNotSupportedException method) {
            return "请求方法不支持：" + method.getMethod();
        }
        if (exception instanceof HttpMediaTypeNotSupportedException mediaType) {
            return "Content-Type 不支持：" + mediaType.getContentType();
        }
        if (exception instanceof HttpMediaTypeNotAcceptableException) {
            return "Accept 无法满足：该路径只提供 application/json";
        }
        return "请求未能完成：HTTP " + statusCode.value();
    }

    /**
     * 从 Jackson 的异常里取字段路径，拼成 {@code lines[0].unitPriceCents} 这种可读形式。
     *
     * <p>路径为空（语法错，还没开始按字段读）就返回空串，调用方据此决定要不要平铺属性。
     */
    private static String fieldPathOf(HttpMessageNotReadableException exception) {
        if (!(exception.getCause() instanceof DatabindException mapping)) {
            return "";
        }
        StringBuilder path = new StringBuilder();
        for (var reference : mapping.getPath()) {
            String name = reference.getPropertyName();
            if (name != null) {
                if (!path.isEmpty()) {
                    path.append('.');
                }
                path.append(name);
            } else {
                path.append('[').append(reference.getIndex()).append(']');
            }
        }
        return path.toString();
    }
}