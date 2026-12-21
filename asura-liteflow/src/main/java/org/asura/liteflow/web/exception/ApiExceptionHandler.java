package org.asura.liteflow.web.exception;

import org.asura.liteflow.exception.InsufficientStockException;
import org.asura.liteflow.exception.OrderFlowException;
import org.asura.liteflow.exception.PaymentRejectedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * RFC 9457 错误响应。
 * <p>
 * 只翻译业务异常，不写 {@code @ExceptionHandler(Exception.class)} 兜底——那会把框架自己的
 * 400/405/415 全变成 500，排查时看不出到底是谁的错。框架出口统一在
 * {@link #handleExceptionInternal} 里翻成中文，404/405/415/406 也不会再漏 Spring 的英文原话。
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(InsufficientStockException.class)
    public ProblemDetail handleInsufficientStock(InsufficientStockException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(ex.getStatus(), ex.getMessage());
        problem.setTitle("库存不足");
        problem.setProperty("skuId", ex.getSkuId());
        problem.setProperty("required", ex.getRequired());
        problem.setProperty("available", ex.getAvailable());
        return problem;
    }

    @ExceptionHandler(PaymentRejectedException.class)
    public ProblemDetail handlePaymentRejected(PaymentRejectedException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(ex.getStatus(), ex.getMessage());
        problem.setTitle("支付被拒");
        problem.setProperty("amount", ex.getAmount());
        problem.setProperty("singleLimit", ex.getLimit());
        return problem;
    }

    @ExceptionHandler(OrderFlowException.class)
    public ProblemDetail handleOrderFlow(OrderFlowException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(ex.getStatus(), ex.getMessage());
        problem.setTitle(ex.getStatus().is5xxServerError() ? "流程执行失败" : "下单失败");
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
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            errors.putIfAbsent(error.getField(), error.getDefaultMessage());
        }
        problem.setProperty("errors", errors);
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
     * 框架自己抛的 4xx（404/405/415/406…）统一出口：Spring 默认把英文原话塞进 detail
     * （例如 {@code Method 'GET' is not supported.}），前端还得自己翻译；这里全部换中文，
     * 但保留「哪个方法不支持、支持哪些 Content-Type、能返回哪些类型」这类可操作信息。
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

    /**
     * 请求体解析失败的中文说明。未知字段（例如把 vip 写成 isVip）单列一条，因为 Jackson 默认
     * 静默忽略未知字段，客户端会拿到 200 但业务结果完全不同——这里让配置开启 fail-on-unknown 后能直接指名。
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
     * {@code lines[0].unitPriceCents} 这种前端能直接定位的路径；取不到时返回空串。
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