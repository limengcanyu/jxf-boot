package org.asura.logstash.web.exception;

import java.util.Locale;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * RFC 9457 错误响应。
 *
 * <p>整改前这个模块一个 advice 都没有：{@code /printLog?level=verbose} 回的是
 * {@code {"timestamp":..,"status":400,"error":"Bad Request","path":..}}——
 * 代码里精心写的中文 reason（"不支持的日志级别：verbose，可用 trace/debug/info/warn/error"）
 * 只进了 {@code ResponseStatusException} 的 message，默认 {@code server.error.include-message=never}
 * 让它一个字都没到客户端。调用方拿到 400，既不知道错在哪，也不知道可用值是哪几个。
 *
 * <p>另一个后果是所有框架级 4xx 都是 Spring 的英文原话，前端按 {@code error} 判类型得维护两套映射。
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /**
     * 已经是 {@code ProblemDetail} 的响应体原样保留 {@code detail}——那里面是业务写的具体原因
     * （比如可用的日志级别列表），只在 {@code title} 上换中文。
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex,
                                                             Object body,
                                                             HttpHeaders headers,
                                                             HttpStatusCode status,
                                                             WebRequest request) {

        // body 有时是 null（比如 ResponseStatusException 只带 status 时），
        // 但异常自己身上还留着业务写的 reason——从 ErrorResponse.getBody() 取回来，
        // 否则"不支持的日志级别：verbose"这种可操作信息又会丢掉
        ProblemDetail problem;
        if (body instanceof ProblemDetail detail) {
            problem = detail;
        }
        else if (ex instanceof ErrorResponse errorResponse) {
            problem = errorResponse.getBody();
        }
        else {
            problem = ProblemDetail.forStatus(status);
        }
        problem.setTitle(titleFor(ex, status));
        // 只有业务自己抛的 ResponseStatusException，其 detail 才是"可操作原因"（可用级别、合法区间），
        // 必须保留；框架异常的 detail 是 Spring 的英文原话（"No static resource nope."），换成中文
        if (problem.getDetail() == null || !(ex instanceof ResponseStatusException)) {
            problem.setDetail(detailFor(ex, status));
        }
        log.warn("错误出口 status={} title={}：{}", status.value(), problem.getTitle(), ex.getMessage());

        HttpHeaders responseHeaders = new HttpHeaders();
        if (headers != null) {
            responseHeaders.putAll(headers);
        }
        if (ex instanceof HttpMediaTypeNotAcceptableException) {
            // 406 时内容协商已经失败，必须显式声明 problem+json，否则响应体可能被写成空
            responseHeaders.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        }
        return ResponseEntity.status(status).headers(responseHeaders).body(problem);
    }

    /**
     * 兜底：{@code ResponseStatusException} 以外、也没被父类接住的异常。
     * 不覆盖 {@code Exception} 本身——那会把容器级错误也变成这个格式。
     */
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ProblemDetail> handleIllegalState(IllegalStateException ex) {
        log.error("服务状态异常", ex);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR, "服务处理请求时发生内部错误");
        problem.setTitle("服务内部错误");
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(problem);
    }

    private String titleFor(Exception ex, HttpStatusCode status) {
        if (ex instanceof NoResourceFoundException) {
            return "接口不存在";
        }
        if (ex instanceof HttpRequestMethodNotSupportedException) {
            return "请求方法不支持";
        }
        if (ex instanceof HttpMediaTypeNotSupportedException) {
            return "不支持的请求类型";
        }
        if (ex instanceof HttpMediaTypeNotAcceptableException) {
            return "不支持的响应类型";
        }
        return status.is5xxServerError() ? "服务内部错误" : "请求不合法";
    }

    private String detailFor(Exception ex, HttpStatusCode status) {
        if (ex instanceof NoResourceFoundException notFound) {
            return "接口不存在：/" + notFound.getResourcePath();
        }
        if (ex instanceof HttpRequestMethodNotSupportedException method) {
            return "该接口不支持 " + method.getMethod().toUpperCase(Locale.ROOT) + " 方法，可用方法："
                    + (method.getSupportedHttpMethods() == null ? "无"
                    : method.getSupportedHttpMethods().stream().map(Object::toString).sorted()
                            .collect(Collectors.joining("、")));
        }
        if (ex instanceof MethodArgumentTypeMismatchException mismatch) {
            // "参数不对"和"哪个参数、收到什么、要什么"是两件事。整改前这里回的是
            // "请求无法处理，请检查请求参数"——调用方传了 count=abc，拿到的 400 里一个字都没提 count
            return "参数 " + mismatch.getName() + " 的值 \"" + mismatch.getValue() + "\" 不合法，需要 "
                    + (mismatch.getRequiredType() == null ? "正确类型"
                    : mismatch.getRequiredType().getSimpleName());
        }
        if (ex instanceof HttpMediaTypeNotSupportedException mediaType) {
            return "不支持的 Content-Type：" + mediaType.getContentType() + "，可用："
                    + mediaType.getSupportedMediaTypes().stream().map(MediaType::toString)
                            .collect(Collectors.joining("、"));
        }
        if (ex instanceof HttpMediaTypeNotAcceptableException acceptable) {
            return "无法按 Accept 头返回，可用：" + acceptable.getSupportedMediaTypes().stream()
                    .map(MediaType::toString).collect(Collectors.joining("、"));
        }
        return status.is5xxServerError() ? "服务处理请求时发生内部错误" : "请求无法处理，请检查请求参数";
    }
}
