package org.asura.mybatis.plus.web;

import org.asura.mybatis.plus.exception.BadRequestException;
import org.asura.mybatis.plus.exception.ConflictException;
import org.asura.mybatis.plus.exception.ResourceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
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
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;

import java.util.stream.Collectors;

/**
 * 统一错误响应（RFC 9457）。
 * <p>
 * 三类业务异常各自映射到固定状态码；没有 {@code @ExceptionHandler(Exception.class)} 兜底——
 * 那个兜底会把 404/405/415 统统变成 500，还会把内部异常原文回给调用方。
 * <p>
 * 数据访问异常单独处理：{@code DataIntegrityViolationException} 的 message 里带完整 SQL、
 * 表名、列名和驱动栈帧，直接回给客户端等于把库结构送出去，这里只留"哪个字段不合法"。
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ResourceNotFoundException.class)
    public ProblemDetail handleNotFound(ResourceNotFoundException ex) {
        return problem(HttpStatus.NOT_FOUND, "资源不存在", ex);
    }

    @ExceptionHandler(ConflictException.class)
    public ProblemDetail handleConflict(ConflictException ex) {
        return problem(HttpStatus.CONFLICT, "当前状态不允许该操作", ex);
    }

    @ExceptionHandler(BadRequestException.class)
    public ProblemDetail handleBadRequest(BadRequestException ex) {
        return problem(HttpStatus.BAD_REQUEST, "请求不合法", ex);
    }

    /**
     * 值超出列宽 / 违反约束：责任在请求数据，回 400。
     * <p>
     * 真正的 message 里有 {@code Data too long for column 'detail'} 和整条 INSERT 语句，
     * 只进日志；响应里给一句能指导改数据的文案。
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail handleDataIntegrity(DataIntegrityViolationException ex) {
        log.warn("数据完整性约束被违反：{}", ex.getMostSpecificCause().getMessage());
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "字段值不合法：长度超出或违反唯一/非空约束");
        detail.setTitle("字段值不合法");
        return detail;
    }

    /** 其余数据库异常一律 500，且不回显 SQL。 */
    @ExceptionHandler(DataAccessException.class)
    public ProblemDetail handleDataAccess(DataAccessException ex) {
        log.error("数据库访问失败", ex);
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
                "数据访问失败，请稍后重试");
        detail.setTitle("服务内部错误");
        return detail;
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
                                                                  HttpHeaders headers,
                                                                  HttpStatusCode status,
                                                                  WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "请求参数校验未通过");
        problem.setTitle("参数校验失败");
        problem.setProperty("errors", ex.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .toList());
        return ResponseEntity.status(status).headers(headers).body(problem);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
                                                                  HttpHeaders headers,
                                                                  HttpStatusCode status,
                                                                  WebRequest request) {
        Throwable root = ex.getMostSpecificCause();
        String field = fieldPathOf(root);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, readableDetail(root, field));
        problem.setTitle("请求体格式错误");
        if (!field.isEmpty()) {
            problem.setProperty("field", field);
        }
        log.warn("请求体解析失败 field={}：{}", field, root.getMessage());
        return ResponseEntity.status(status).headers(headers).body(problem);
    }

    /**
     * 路径变量 / 查询参数类型不对（{@code /api/users/abc}、{@code status=XXX}）。
     * 父类没有这个钩子，只能自己注册；否则会落到 {@code /error} 给出 Spring 的英文原话
     * {@code Failed to convert 'id' with value: 'abc'}。
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "参数 " + ex.getName() + " 的值 [" + ex.getValue() + "] 类型不合法");
        problem.setTitle("请求参数格式错误");
        problem.setProperty("field", ex.getName());
        return problem;
    }

    /**
     * 框架自己抛的 4xx（404/405/415/406…）统一出口：Spring 默认把英文原话塞进 detail
     * （{@code Method 'DELETE' is not supported.}、{@code No static resource api/nope.}），
     * 这里全部换中文，但保留"哪个方法不支持、支持哪些类型"这类可操作信息。
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex,
                                                             Object body,
                                                             HttpHeaders headers,
                                                             HttpStatusCode status,
                                                             WebRequest request) {
        String title;
        String detail;
        if (ex instanceof NoResourceFoundException notFound) {
            title = "接口不存在";
            detail = "接口不存在：/" + notFound.getResourcePath();
        } else if (ex instanceof HttpRequestMethodNotSupportedException method) {
            title = "请求方法不支持";
            detail = "该接口不支持 " + method.getMethod() + " 方法，可用方法："
                    + (method.getSupportedHttpMethods() == null ? "无"
                    : method.getSupportedHttpMethods().stream().map(Object::toString).sorted()
                            .collect(Collectors.joining("、")));
        } else if (ex instanceof HttpMediaTypeNotSupportedException mediaType) {
            title = "不支持的请求类型";
            detail = "不支持的 Content-Type：" + mediaType.getContentType() + "，可用："
                    + mediaType.getSupportedMediaTypes().stream().map(MediaType::toString)
                            .collect(Collectors.joining("、"));
        } else if (ex instanceof HttpMediaTypeNotAcceptableException acceptable) {
            title = "不支持的响应类型";
            detail = "无法按 Accept 头返回，可用：" + acceptable.getSupportedMediaTypes().stream()
                    .map(MediaType::toString).collect(Collectors.joining("、"));
        } else {
            title = status.is5xxServerError() ? "服务内部错误" : "请求不合法";
            detail = status.is5xxServerError() ? "服务处理请求时发生内部错误" : "请求无法处理，请检查请求参数";
        }

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        log.warn("框架错误出口 status={} title={}：{}", status.value(), title, ex.getMessage());

        HttpHeaders responseHeaders = new HttpHeaders();
        responseHeaders.putAll(headers);
        if (ex instanceof HttpMediaTypeNotAcceptableException) {
            // 406 时内容协商已失败，必须显式声明 problem+json，否则响应体可能被写成空
            responseHeaders.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        }
        return ResponseEntity.status(status).headers(responseHeaders).body(problem);
    }

    private ProblemDetail problem(HttpStatus status, String title, RuntimeException ex) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(status, ex.getMessage());
        detail.setTitle(title);
        return detail;
    }

    /**
     * 请求体解析失败的中文说明。未知字段（例如把 age 写成 userAge）单列一条：
     * Jackson 默认静默忽略未知字段，客户端会拿到 2xx 但业务字段落成默认值。
     */
    static String readableDetail(Throwable cause, String field) {
        if (cause instanceof UnrecognizedPropertyException unrecognized) {
            return "请求体包含未知字段：" + unrecognized.getPropertyName() + "，请检查字段拼写";
        }
        if (!field.isEmpty()) {
            return "请求体无法解析：字段 " + field + " 的类型不匹配或格式有误";
        }
        return "请求体无法解析，请检查 JSON 格式与字段类型";
    }

    /**
     * Jackson 3 把出错位置放在 {@code getPath()} 里（属性名 + 数组下标），拼成
     * {@code items[0].qty} 这种前端能直接定位的路径；取不到时返回空串。
     */
    static String fieldPathOf(Throwable cause) {
        if (!(cause instanceof DatabindException databind)) {
            return "";
        }
        StringBuilder path = new StringBuilder();
        for (JacksonException.Reference reference : databind.getPath()) {
            if (reference.getPropertyName() != null) {
                if (!path.isEmpty()) {
                    path.append('.');
                }
                path.append(reference.getPropertyName());
            } else if (reference.getIndex() >= 0) {
                path.append('[').append(reference.getIndex()).append(']');
            }
        }
        return path.toString();
    }
}