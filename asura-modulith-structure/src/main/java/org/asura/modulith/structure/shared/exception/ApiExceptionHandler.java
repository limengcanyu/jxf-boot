package org.asura.modulith.structure.shared.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * 全局错误处理（RFC 9457）。
 * <p>
 * 放在 shared 而不是某个业务模块里：错误格式是全应用契约，不属于任何模块。
 * 同样没有 {@code Exception.class} 兜底——它会把 404 变成 500。
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(UserNotFoundException.class)
    public ProblemDetail handleUserNotFound(UserNotFoundException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        problem.setTitle("用户不存在");
        return problem;
    }

    @ExceptionHandler(OrderNotFoundException.class)
    public ProblemDetail handleOrderNotFound(OrderNotFoundException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        problem.setTitle("订单不存在");
        return problem;
    }

    @ExceptionHandler(ProductNotFoundException.class)
    public ProblemDetail handleProductNotFound(ProductNotFoundException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        problem.setTitle("商品不存在");
        return problem;
    }

    @ExceptionHandler(DuplicateUsernameException.class)
    public ProblemDetail handleDuplicateUsername(DuplicateUsernameException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problem.setTitle("用户名已存在");
        return problem;
    }

    /**
     * 框架自带的 4xx（404/405/406/415/参数类型不匹配）统一换中文。
     *
     * <p>不覆写的话它们走父类默认实现：{@code title} 是英文 ReasonPhrase（{@code Not Found} /
     * {@code Method Not Allowed}），{@code detail} 是框架英文原句（{@code No static resource api/nope.}、
     * {@code Failed to convert 'id' with value: 'abc'}）。同一个接口，业务错误回中文、路径写错回英文，
     * 调用方会以为是两套系统。
     *
     * <p>这里仍不接 {@code Exception.class}：本类只处理"请求本身有问题"的 4xx，真正的服务端故障继续冒泡成 500，
     * 不会被包装成"请求无法完成"。
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                             HttpStatusCode statusCode, WebRequest request) {
        log.debug("框架 4xx：status={}，异常={}", statusCode.value(), ex.getMessage());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(statusCode, detailOf(ex, statusCode));
        problem.setTitle(titleOf(ex, statusCode));
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(statusCode).headers(headers);
        if (statusCode.value() == HttpStatus.NOT_ACCEPTABLE.value()) {
            // 406 的错误响应本身也要过内容协商，不指定 problem+json 就会写出空体
            builder.contentType(MediaType.APPLICATION_PROBLEM_JSON);
        }
        return builder.body(problem);
    }

    private static String titleOf(Exception ex, HttpStatusCode statusCode) {
        if (ex instanceof MethodArgumentTypeMismatchException) {
            return "请求参数不合法";
        }
        return switch (statusCode.value()) {
            case 400 -> "请求参数不合法";
            case 404 -> "资源不存在";
            case 405 -> "请求方法不支持";
            case 406 -> "无法满足 Accept";
            case 415 -> "Content-Type 不支持";
            default -> statusCode.is5xxServerError() ? "服务端错误" : "请求无法完成";
        };
    }

    private static String detailOf(Exception ex, HttpStatusCode statusCode) {
        if (ex instanceof MethodArgumentTypeMismatchException mismatch) {
            return "参数 " + mismatch.getName() + " 的值 [" + mismatch.getValue() + "] 类型不合法";
        }
        if (ex instanceof NoResourceFoundException notFound) {
            String path = notFound.getResourcePath();
            return "资源不存在：" + (path.startsWith("/") ? path : "/" + path);
        }
        if (ex instanceof HttpRequestMethodNotSupportedException method) {
            return "请求方法不支持：" + method.getMethod();
        }
        if (ex instanceof HttpMediaTypeNotSupportedException mediaType) {
            return "Content-Type 不支持：" + mediaType.getContentType();
        }
        if (ex instanceof HttpMediaTypeNotAcceptableException) {
            return "Accept 无法满足：该路径只提供 application/json";
        }
        return "请求未能完成：HTTP " + statusCode.value();
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
                                                                   HttpHeaders headers,
                                                                   HttpStatusCode status,
                                                                   WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "请求体无法解析，请检查 JSON 格式与字段类型");
        problem.setTitle("请求体格式错误");
        return ResponseEntity.status(status).headers(headers).body(problem);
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
}
