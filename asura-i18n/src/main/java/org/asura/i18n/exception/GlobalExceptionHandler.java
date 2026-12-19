package org.asura.i18n.exception;

import org.asura.i18n.enums.CommonErrorEnum;
import org.asura.i18n.utils.I18nEnumUtils;
import org.asura.i18n.utils.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * 全局异常处理器（支持国际化）
 *
 * <p>客户端把请求写错时不能落进 {@code Exception} 兜底变成 500：缺必填查询参数
 * （{@code /enum-desc-param} 不传 amount）、参数类型不对（{@code amount=abc}）、
 * 请求方法不支持，这些问题的责任在调用方，状态码必须是 400/405，
 * 否则调用方会当成服务端故障去重试。
 *
 * <p>注意：状态码指的是**HTTP 状态码**，不是只写在响应体 {@code code} 里。
 * 原来四个方法都返回裸 {@link Result}，HTTP 状态一律是 200，客户端和网关看到 200
 * 就当成功——注释写着"状态码必须是 400/405"，实际一个都没落地。现在统一用
 * {@link ResponseEntity} 把状态码真正写进响应行，{@code Result.code} 与 HTTP 状态保持一致。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * 处理自定义业务异常
     */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Result<?>> handleBusinessException(BusinessException e) {
        String errorMsg = e.getErrorEnum().getDesc();
        log.error("业务异常：{}，Locale：{}", errorMsg, LocaleContextHolder.getLocale(), e);
        return respond(e.getCode(), errorMsg);
    }

    /**
     * 请求本身不合法：坏 JSON、缺必填参数、查询/路径参数类型不匹配。
     */
    @ExceptionHandler({HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class})
    public ResponseEntity<Result<?>> handleBadRequest(Exception e) {
        String errorMsg = CommonErrorEnum.PARAM_ERROR.getDesc();
        log.debug("请求不合法：{}，Locale：{}", e.getMessage(), LocaleContextHolder.getLocale());
        return respond(400, errorMsg);
    }

    /**
     * 请求方法不支持，例如对只声明了 GET 的接口发 POST。
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Result<?>> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        log.debug("请求方法不支持：{}", e.getMessage());
        return respond(405, "请求方法不支持：" + e.getMethod());
    }

    /**
     * 处理通用异常
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<?>> handleException(Exception e) {
        String errorMsg = I18nEnumUtils.getDesc(CommonErrorEnum.SYSTEM_ERROR);
        log.error("系统异常：{}，Locale：{}", errorMsg, LocaleContextHolder.getLocale(), e);
        return respond(500, errorMsg);
    }

    /**
     * HTTP 状态码与响应体 {@code code} 用同一个值，避免"体里 400、行上 200"的自相矛盾。
     */
    private static ResponseEntity<Result<?>> respond(int status, String msg) {
        return ResponseEntity.status(status).body(Result.error(status, msg));
    }

}