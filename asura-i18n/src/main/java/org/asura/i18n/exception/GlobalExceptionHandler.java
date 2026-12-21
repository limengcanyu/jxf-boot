package org.asura.i18n.exception;

import org.asura.i18n.enums.CommonErrorEnum;
import org.asura.i18n.enums.I18nEnum;
import org.asura.i18n.utils.I18nEnumUtils;
import org.asura.i18n.utils.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 全局异常处理器（支持国际化）
 *
 * <p>客户端把请求写错时不能落进 {@code Exception} 兜底变成 500：缺必填查询参数
 * （{@code /enum-desc-param} 不传 amount）、参数类型不对（{@code amount=abc}）、
 * 请求方法不支持，这些问题的责任在调用方，状态码必须是 400/405，
 * 否则调用方会当成服务端故障去重试。
 *
 * <p>本模块既然叫 i18n，这些错误文案也必须是国际化的：原先 405 的文案是硬编码中文
 * （{@code "请求方法不支持：" + method}），带 {@code Accept-Language: en} 依旧回中文，
 * 在一个多语言模块里说不过去。现在新增的 404/415 和改造后的 405 都从
 * {@link CommonErrorEnum} 取，状态码与文案同源。
 *
 * <p>注意：状态码指的是**HTTP 状态码**，不是只写在响应体 {@code code} 里。
 * 原来四个方法都返回裸 {@link Result}，HTTP 状态一律是 200，客户端和网关看到 200
 * 就当成功——注释写着"状态码必须是 400/405"，实际一个都没落地。现在统一用
 * {@link ResponseEntity} 把状态码真正写进响应行，{@code Result.code} 与 HTTP 状态保持一致。
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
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
        log.debug("请求不合法：{}，Locale：{}", e.getMessage(), LocaleContextHolder.getLocale());
        return respond(CommonErrorEnum.PARAM_ERROR);
    }

    /**
     * 请求方法不支持，例如对只声明了 GET 的接口发 POST。
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Result<?>> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        log.debug("请求方法不支持：{}", e.getMessage());
        return respond(CommonErrorEnum.METHOD_NOT_ALLOWED, e.getMethod());
    }

    /**
     * 路径不存在。
     *
     * <p>实测 {@code GET /nope} 返回的是 **500「系统繁忙」**：{@code NoResourceFoundException}
     * 继承 {@code ServletException}，没被显式接住就落进 {@code Exception} 兜底。
     * 调用方看到 500 会重试、监控会告警，而实际只是 URL 写错。</p>
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Result<?>> handleNoResource(NoResourceFoundException e) {
        log.debug("路径不存在：{}", e.getResourcePath());
        return respond(CommonErrorEnum.PATH_NOT_FOUND, "/" + e.getResourcePath());
    }

    /**
     * Content-Type 不支持。
     *
     * <p>本模块目前没有接收请求体的接口，真端口打不出 415（会先被判成 405），
     * 但作为公共异常出口必须补齐：一旦有人加了 {@code @PostMapping}，缺这条就会变 500。</p>
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Result<?>> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        log.debug("Content-Type 不支持：{}", e.getContentType());
        return respond(CommonErrorEnum.UNSUPPORTED_MEDIA_TYPE, String.valueOf(e.getContentType()));
    }

    /**
     * 处理通用异常
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<?>> handleException(Exception e) {
        String errorMsg = I18nEnumUtils.getDesc(CommonErrorEnum.SYSTEM_ERROR);
        log.error("系统异常：{}，Locale：{}", errorMsg, LocaleContextHolder.getLocale(), e);
        return respond(CommonErrorEnum.SYSTEM_ERROR);
    }

    /**
     * 错误枚举自带状态码与文案：HTTP 状态行与响应体 {@code code} 永远是同一个值。
     *
     * <p>带 {@code args} 的走 {@code MessageFormat} 占位符填充（如"请求方法不支持：{0}"）。
     * 不能把 {@code getDescWithArgs(...)} 的结果传进来——那条重载要的是枚举或 {@code int}，
     * 传 {@code String} 编译不过。</p>
     */
    private static ResponseEntity<Result<?>> respond(I18nEnum errorEnum, Object... args) {
        String msg = args.length == 0 ? errorEnum.getDesc() : errorEnum.getDescWithArgs(args);
        return respond(errorEnum.httpStatus(), msg);
    }

    /**
     * HTTP 状态码与响应体 {@code code} 用同一个值，避免"体里 400、行上 200"的自相矛盾。
     */
    private static ResponseEntity<Result<?>> respond(int status, String msg) {
        return ResponseEntity.status(status).body(Result.error(status, msg));
    }

}