package org.asura.mybatisplus.druid.dynamic.datasource.web;

import jakarta.servlet.http.HttpServletRequest;
import org.asura.mybatisplus.druid.dynamic.datasource.exception.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 只处理"预期内"的异常，不放 {@code Exception.class} 兜底——那样 404 也会变 500。
 *
 * <p>两件事必须同时成立，缺一件客户端就要写两套解析：
 * <ul>
 *   <li><b>状态码别被洗</b>：4xx 原样吐回去，不能变 500。</li>
 *   <li><b>形状要一样</b>：业务错的 {@link ApiException} 和框架自己抛的 404/405/415/406/坏 JSON，
 *       都出同一套 {@link Problems} 信封。</li>
 * </ul>
 *
 * <p>{@code @Order(HIGHEST_PRECEDENCE)} 不能省：Boot 自带的 {@code ResponseEntityExceptionHandler}
 * 也会接这些框架异常，谁先谁后不确定时，实测就是"有时是我们的信封、有时是 Boot 的默认体"。
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ProblemDetail> handleApiException(ApiException e, HttpServletRequest request) {
        return Problems.response(Problems.of(e.status(), e.getMessage(), request.getRequestURI()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleValidation(MethodArgumentNotValidException e,
                                                          HttpServletRequest request) {
        ProblemDetail problem = Problems.of(HttpStatus.BAD_REQUEST, "请求参数校验未通过", request.getRequestURI());
        List<Map<String, String>> errors = e.getBindingResult().getFieldErrors().stream()
                .map(error -> Map.of("field", error.getField(),
                        "message", error.getDefaultMessage() == null ? "非法值" : error.getDefaultMessage()))
                .toList();
        problem.setProperty("errors", errors);
        log.debug("参数校验失败：{}", errors);
        return Problems.response(problem);
    }

    /**
     * 路径变量/查询参数类型不对：{@code GET /api/users/abc} 要的是 {@code Long}。
     * <p>
     * 这条曾经没人接：它既不是 {@code ApiException} 也不在框架的"已映射"清单里，
     * 于是直接落到 Boot 的默认错误页——英文 title、带 {@code timestamp}，
     * 与本模块"所有错误同一套信封"的承诺正好相反。而前端把 id 传成空串/字符串是很常见的错。
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ProblemDetail> handleTypeMismatch(MethodArgumentTypeMismatchException e,
                                                            HttpServletRequest request) {
        String expected = e.getRequiredType() == null ? "期望类型" : e.getRequiredType().getSimpleName();
        ProblemDetail problem = Problems.of(HttpStatus.BAD_REQUEST,
                "参数 " + e.getName() + " 的值 " + e.getValue() + " 无法转换为 " + expected,
                request.getRequestURI());
        problem.setProperty("field", e.getName());
        return Problems.response(problem);
    }

    /** 请求体不是合法 JSON（少引号、多逗号之类）。Jackson 的英文原文不能直接抛给客户端。 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleUnreadableBody(HttpMessageNotReadableException e,
                                                             HttpServletRequest request) {
        log.debug("请求体解析失败：{}", e.getMessage());
        return Problems.response(Problems.of(HttpStatus.BAD_REQUEST,
                "请求体不是合法的 JSON，请检查格式后重试", request.getRequestURI()));
    }

    /** 路径根本不存在。Spring 6.1+ 由静态资源处理器抛，路径只在请求里，用它更准。 */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ProblemDetail> handleNoResource(NoResourceFoundException e, HttpServletRequest request) {
        return Problems.response(Problems.of(HttpStatus.NOT_FOUND,
                "接口不存在：" + request.getMethod() + " " + request.getRequestURI(), request.getRequestURI()));
    }

    /** 关掉静态资源映射后走这条，效果同上。 */
    @ExceptionHandler(NoHandlerFoundException.class)
    public ResponseEntity<ProblemDetail> handleNoHandler(NoHandlerFoundException e, HttpServletRequest request) {
        return Problems.response(Problems.of(HttpStatus.NOT_FOUND,
                "接口不存在：" + e.getHttpMethod() + " " + e.getRequestURL(), request.getRequestURI()));
    }

    /** 路径对、方法不对。要把"这个接口支持哪些方法"告诉客户端，否则只能靠猜。 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleMethodNotSupported(HttpRequestMethodNotSupportedException e,
                                                                  HttpServletRequest request) {
        Set<HttpMethod> supported = e.getSupportedHttpMethods();
        List<String> names = supported == null
                ? List.of()
                : supported.stream().map(HttpMethod::name).sorted().toList();
        ProblemDetail problem = Problems.of(HttpStatus.METHOD_NOT_ALLOWED,
                names.isEmpty()
                        ? "该接口不支持 " + e.getMethod() + " 方法"
                        : "该接口只支持 " + String.join("/", names) + "，收到 " + e.getMethod(),
                request.getRequestURI());
        problem.setProperty("supported", names);
        return Problems.response(problem);
    }

    /** Content-Type 不对（比如表单打 JSON 接口）。要说清只收什么。 */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e,
                                                                     HttpServletRequest request) {
        List<String> supported = e.getSupportedMediaTypes().stream().map(MediaType::toString).toList();
        MediaType received = e.getContentType();
        ProblemDetail problem = Problems.of(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "请求体只接受 " + String.join("/", supported) + "，收到 "
                        + (received == null ? "未知类型" : received.toString()),
                request.getRequestURI());
        problem.setProperty("supported", supported);
        return Problems.response(problem);
    }

    /**
     * 客户端 Accept 要的格式我们产不出来。改造前这条回 406 + 空 body，
     * 因为错误响应自己也要过内容协商，协商失败就写不出东西。
     */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<ProblemDetail> handleNotAcceptable(HttpMediaTypeNotAcceptableException e,
                                                             HttpServletRequest request) {
        List<String> producible = e.getSupportedMediaTypes().stream().map(MediaType::toString).toList();
        ProblemDetail problem = Problems.of(HttpStatus.NOT_ACCEPTABLE,
                "Accept 指定的类型无法产出，本接口只能产出 " + String.join("/", producible),
                request.getRequestURI());
        problem.setProperty("producible", producible);
        return Problems.response(problem);
    }
}