package org.asura.hazelcast.web.exception;

import com.hazelcast.core.HazelcastException;
import com.hazelcast.core.HazelcastInstanceNotActiveException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.stream.Collectors;

/**
 * RFC 9457 错误响应。
 *
 * <p>这个模块原来一个 advice 都没有：接口自己的 200 是中文业务数据，框架抛的 404/405/406 却是
 * Spring 的英文原话（{@code {"timestamp":..,"status":404,"error":"Not Found","path":..}}），
 * 前端按 {@code error} 判类型得维护两套映射；而 Hazelcast 一抖动（成员掉线、实例已关闭、操作超时）
 * 就直接 500，调用方看到的是"服务端 bug"，实际是"过一秒重试就好"。
 *
 * <p>不写 {@code @ExceptionHandler(Exception.class)} 兜底——那会把框架自己的 400/405/415 全变成 500，
 * 排查时看不出到底是谁的错。
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /**
     * 集群侧异常：成员掉线、实例已关闭、操作超时。这些都属于"过一会儿重试可能就好"，
     * 回 503 + {@code Retry-After}，让调用方能区分"我的请求有问题"和"集群正在恢复"。
     *
     * <p>必须同时列 {@link HazelcastInstanceNotActiveException}：它虽然叫 Hazelcast 异常，
     * 但 {@code extends IllegalStateException}，和 {@link HazelcastException} 毫无继承关系，
     * 只写后者接不住"实例已关闭"这条最常见的抖动。可重试的
     * {@code RetryableHazelcastException}/{@code TargetDisconnectedException}/{@code OperationTimeoutException}
     * 都在 {@link HazelcastException} 之下，已被覆盖。
     */
    @ExceptionHandler({HazelcastException.class, HazelcastInstanceNotActiveException.class})
    public ResponseEntity<ProblemDetail> handleHazelcast(RuntimeException ex) {
        log.warn("Hazelcast 操作失败：{}", ex.getMessage(), ex);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.SERVICE_UNAVAILABLE, "分布式缓存暂不可用，请稍后重试");
        problem.setTitle("集群暂不可用");
        problem.setProperty("reason", ex.getClass().getSimpleName());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, "1")
                .body(problem);
    }

    /**
     * 框架自己抛的 4xx（404/405/415/406…）统一出口：Spring 默认把英文原话塞进 {@code error}/detail
     * （{@code Method 'GET' is not supported.}），前端还得自己翻译；这里全部换成中文，
     * 但保留"哪个方法不支持、支持哪些 Content-Type、能返回哪些类型"这类可操作信息。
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
}