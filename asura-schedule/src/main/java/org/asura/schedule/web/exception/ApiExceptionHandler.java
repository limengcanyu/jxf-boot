package org.asura.schedule.web.exception;

import org.asura.schedule.domain.SettlementStatus;
import org.asura.schedule.exception.JobNotRegisteredException;
import org.asura.schedule.exception.JobNotScheduledException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.NonNull;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Arrays;
import java.util.List;

/**
 * 错误响应统一走 RFC 9457（{@code ProblemDetail}），标题与 detail 都是中文。
 *
 * <p>业务异常只占一半：{@code /api/jobs/nope} 是"任务不存在"，{@code /api/nope} 是"路径不存在"，
 * {@code /api/settlements?status=bogus} 是"枚举值不对"。后两种由框架抛出，不在这里接住时
 * 会由 Boot 自己的 {@code ProblemDetailsExceptionHandler} 处理——形状一样，但标题是英文
 * {@code Not Found} / {@code Bad Request}，detail 还会把 {@code No static resource api/nope.}
 * 这种内部说法端给调用方。同一份 API 一半中文一半英文，前端按 {@code title} 判断就得维护两套。
 *
 * <p>所以本类<b>真的</b>继承 {@link ResponseEntityExceptionHandler}（而不是靠
 * {@code spring.mvc.problemdetails.enabled=true} 兜着），并覆写四条框架出口的标题与 detail。
 * 类上必须有 {@code @Order(HIGHEST_PRECEDENCE)}：父类同时被 Boot 注册成 advice，
 * 优先级不定就会时中时不中。
 *
 * <p>不写 {@code Exception.class} 兜底：那会把真实故障洗成"未知错误"，也会让 4xx 变成 500。
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(JobNotRegisteredException.class)
    public ProblemDetail handleJobNotRegistered(JobNotRegisteredException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        problem.setTitle("任务不存在");
        return problem;
    }

    /**
     * 任务在、但没挂 cron 触发器 → 409：这是配置状态与请求冲突（暂停/恢复一个没有闹钟的任务），
     * 不是资源不存在。给 404 会让调用方以为任务被删了，跑去重复注册。
     */
    @ExceptionHandler(JobNotScheduledException.class)
    public ProblemDetail handleJobNotScheduled(JobNotScheduledException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problem.setTitle("任务未挂 cron 触发器");
        return problem;
    }

    /**
     * 参数转不过去：{@code ?status=bogus} 这类。
     *
     * <p>父类给的原文是 {@code Failed to convert 'status' with value: 'bogus'}——英文，而且
     * <b>不说合法取值是什么</b>。枚举参数尤其该列出来，否则调用方只能去翻文档。
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        Class<?> required = ex.getRequiredType();
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "参数 " + ex.getName() + " 的取值不合法：" + ex.getValue() + describeAllowed(required));
        problem.setTitle("参数取值不合法");
        problem.setProperty("parameter", ex.getName());
        problem.setProperty("rejectedValue", ex.getValue());
        return problem;
    }

    /** 路径不存在：说清是哪个路径，不把 {@code No static resource ...} 这种内部说法端出去 */
    @Override
    protected ResponseEntity<Object> handleNoResourceFoundException(@NonNull NoResourceFoundException ex,
                                                                    @NonNull HttpHeaders headers,
                                                                    @NonNull HttpStatusCode status,
                                                                    @NonNull WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "资源不存在：" + path(ex));
        problem.setTitle("资源不存在");
        return ResponseEntity.status(status).headers(headers).body(problem);
    }

    /** 动词不对：说清收到什么、这个路径支持哪些 */
    @Override
    protected ResponseEntity<Object> handleHttpRequestMethodNotSupported(
            @NonNull HttpRequestMethodNotSupportedException ex, @NonNull HttpHeaders headers,
            @NonNull HttpStatusCode status, @NonNull WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status,
                "请求方法不支持：" + ex.getMethod() + "，该路径支持：" + supportedMethods(ex));
        problem.setTitle("请求方法不支持");
        return ResponseEntity.status(status).headers(headers).body(problem);
    }

    /** Content-Type 不接受。本模块没有带请求体的接口，真端口打不出来，由单测钉形状 */
    @Override
    protected ResponseEntity<Object> handleHttpMediaTypeNotSupported(
            @NonNull HttpMediaTypeNotSupportedException ex, @NonNull HttpHeaders headers,
            @NonNull HttpStatusCode status, @NonNull WebRequest request) {
        String supported = ex.getSupportedMediaTypes().isEmpty()
                ? "未知" : ex.getSupportedMediaTypes().toString();
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status,
                "Content-Type 不支持：" + ex.getContentType() + "，该路径支持：" + supported);
        problem.setTitle("Content-Type 不支持");
        return ResponseEntity.status(status).headers(headers).body(problem);
    }

    /** Accept 满足不了：说清这个路径实际只产出什么 */
    @Override
    protected ResponseEntity<Object> handleHttpMediaTypeNotAcceptable(
            @NonNull HttpMediaTypeNotAcceptableException ex, @NonNull HttpHeaders headers,
            @NonNull HttpStatusCode status, @NonNull WebRequest request) {
        String provided = ex.getSupportedMediaTypes().isEmpty()
                ? "未知" : ex.getSupportedMediaTypes().toString();
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "Accept 无法满足：该路径只提供 " + provided);
        problem.setTitle("无法满足 Accept");
        return ResponseEntity.status(status).headers(headers).body(problem);
    }

    /**
     * 兜底出口：上面四条各自覆写的是"最常被打到"的框架异常，剩下还有 400（缺必需请求参数）、
     * 5xx 等一堆走父类默认实现——它们同样带英文 reason phrase。
     * <p>
     * 这里只统一标题，<b>不</b>把 {@code ex.getMessage()} 写进 detail：那条消息是给日志看的内部措辞
     * （类名、参数值、SQL 片段都可能在里面）。原始异常只进 debug 日志。
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(@NonNull Exception ex, Object body,
                                                             @NonNull HttpHeaders headers,
                                                             @NonNull HttpStatusCode status,
                                                             @NonNull WebRequest request) {
        // 不沿用父类塞进 body 的 ProblemDetail：它的 detail 是 ex.getMessage()，英文且带内部措辞
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "请求未能完成：HTTP " + status.value());
        problem.setTitle(titleOf(status));
        log.debug("框架异常出口 status={} type={} message={}", status.value(),
                ex.getClass().getSimpleName(), ex.getMessage());
        return ResponseEntity.status(status).headers(headers).body(problem);
    }

    /**
     * 框架出口的中文标题。
     * <p>
     * 只列真能走到这里的状态码：404/405/406/415 各有专门的覆写方法，不会落到兜底出口——
     * 在这里给它们留 case 就是永远执行不到的死分支（覆盖率会掉，读代码的人还以为它们有用）。
     */
    private static String titleOf(HttpStatusCode status) {
        return switch (status.value()) {
            case 400 -> "请求参数不合法";
            case 409 -> "请求与当前状态冲突";
            default -> status.is5xxServerError() ? "服务内部错误" : "请求处理失败";
        };
    }

    /** 枚举参数把合法取值列出来；其它类型只说期望的类型名 */
    private static String describeAllowed(Class<?> required) {
        if (required == null) {
            return "，期望的类型未知";
        }
        if (required.isEnum()) {
            List<String> constants = Arrays.stream(required.getEnumConstants()).map(String::valueOf).toList();
            return "，只接受：" + String.join(", ", constants);
        }
        return "，期望类型：" + required.getSimpleName();
    }

    /** {@code getResourcePath()} 的前导斜杠取决于构造时传了什么，先判有没有再补 */
    private static String path(NoResourceFoundException ex) {
        String resourcePath = ex.getResourcePath();
        if (resourcePath == null || resourcePath.isBlank()) {
            return "该路径";
        }
        return resourcePath.startsWith("/") ? resourcePath : "/" + resourcePath;
    }

    private static String supportedMethods(HttpRequestMethodNotSupportedException ex) {
        if (ex.getSupportedHttpMethods() == null || ex.getSupportedHttpMethods().isEmpty()) {
            return "未知";
        }
        return String.join(", ", ex.getSupportedHttpMethods().stream()
                .map(org.springframework.http.HttpMethod::name).toList());
    }
}