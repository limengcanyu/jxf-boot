package org.asura.statemachine.web.exception;

import org.asura.statemachine.exception.IllegalTransitionException;
import org.asura.statemachine.exception.OrderException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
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
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 统一错误响应，格式为 RFC 9457 / RFC 7807 的 {@code application/problem+json}。
 * <p>
 * 注意这里<b>没有</b> {@code @ExceptionHandler(Exception.class)}：
 * 一把梭兜底会把 Spring 自己的 400/405/415（比如缺参数、方法不支持）全部变成 500，还掩盖真实缺陷。
 * 框架 4xx 走 {@link #handleExceptionInternal}（405/415/406/404 各一句中文），
 * 业务异常由下面几个 handler 翻译。
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(IllegalTransitionException.class)
    public ProblemDetail handleIllegalTransition(IllegalTransitionException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(ex.getStatus(), ex.getMessage());
        problem.setTitle(ex.getTitle());
        problem.setProperty("currentStatus", ex.getCurrentStatus().name());
        problem.setProperty("rejectedEvent", ex.getEvent().name());
        problem.setProperty("allowedEvents", ex.getAllowedEvents().stream().map(Enum::name).toList());
        return problem;
    }

    @ExceptionHandler(OrderException.class)
    public ProblemDetail handleOrderException(OrderException ex) {
        // 标题由异常自己给（「订单不存在」「订单号已存在」「状态已被并发修改」…），
        // 不再统一成「业务处理失败」——那样 404 也在说"处理失败"，前端只能去解析中文 detail
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(ex.getStatus(), ex.getMessage());
        problem.setTitle(ex.getTitle());
        return problem;
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
                                                                  HttpHeaders headers,
                                                                  HttpStatusCode status,
                                                                  WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "请求参数校验失败");
        problem.setTitle("参数校验失败");
        Map<String, String> errors = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(error -> errors.putIfAbsent(error.getField(), error.getDefaultMessage()));
        problem.setProperty("errors", errors);
        return ResponseEntity.status(status).headers(headers).body(problem);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
                                                                   HttpHeaders headers,
                                                                   HttpStatusCode status,
                                                                   WebRequest request) {
        // 请求体不是合法 JSON、或字段类型对不上：这是客户端问题，报 400，不要把堆栈刷进 error 日志
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "请求体无法解析，请检查 JSON 格式与字段类型");
        problem.setTitle("请求体格式错误");
        // 字段拼错时 Jackson 的原文是"Unrecognized field \"orderNoX\" (class …)"，把字段名提出来单独给一个键，
        // 前端才能标红那个输入框，而不是让用户自己去读一句英文
        String unrecognized = unrecognizedFieldOf(ex.getMostSpecificCause());
        if (unrecognized != null) {
            problem.setDetail("请求体包含未知字段：" + unrecognized + "，请检查字段拼写");
            problem.setProperty("field", unrecognized);
        }
        log.warn("请求体解析失败：{}", ex.getMostSpecificCause().getMessage());
        return ResponseEntity.status(status).headers(headers).body(problem);
    }

    /**
     * 框架自己抛的 4xx 统一翻中文。
     * <p>
     * 不覆写这个方法时，Spring 会把英文原话原样塞进 {@code detail}：
     * {@code No static resource api/nope.}、{@code Method 'PUT' is not supported.}、
     * {@code Content-Type 'text/plain;charset=UTF-8' is not supported.}、
     * {@code Acceptable representations: [application/json, …]}。
     * 业务异常全是中文，一到这几个出口就变英文，前端只能按状态码猜。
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
            // 406 时内容协商已经失败，必须显式声明 problem+json，否则响应体可能被写成空
            responseHeaders.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        }
        return ResponseEntity.status(status).headers(responseHeaders).body(problem);
    }

    /**
     * 从 Jackson 的"未知字段"异常里取出字段名。用反射读而不是直接 import 异常类型：
     * 这个 handler 不该为一条文案把 Jackson 的异常类拉进编译依赖，也免得跟着 Jackson 小版本改签名。
     */
    static String unrecognizedFieldOf(Throwable cause) {
        if (cause == null || !"UnrecognizedPropertyException".equals(cause.getClass().getSimpleName())) {
            return null;
        }
        try {
            var getter = cause.getClass().getMethod("getPropertyName");
            return String.valueOf(getter.invoke(cause));
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }
}