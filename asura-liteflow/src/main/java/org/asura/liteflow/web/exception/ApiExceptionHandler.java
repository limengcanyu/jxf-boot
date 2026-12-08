package org.asura.liteflow.web.exception;

import org.asura.liteflow.service.exception.InsufficientStockException;
import org.asura.liteflow.service.exception.OrderFlowException;
import org.asura.liteflow.service.exception.PaymentRejectedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * RFC 9457 错误响应。
 * <p>
 * 只翻译业务异常，不写 {@code @ExceptionHandler(Exception.class)} 兜底——那会把框架自己的
 * 400/405/415 全变成 500，排查时看不出到底是谁的错。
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
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "请求体无法解析，请检查 JSON 格式与字段类型");
        problem.setTitle("请求体格式错误");
        log.warn("请求体解析失败：{}", ex.getMostSpecificCause().getMessage());
        return ResponseEntity.status(status).headers(headers).body(problem);
    }
}
