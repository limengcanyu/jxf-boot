package org.asura.cosid.web;

import java.util.NoSuchElementException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * 全模块唯一的错误出口，形状沿用 RFC 9457（{@code ProblemDetail}），与仓库其它模块一致。
 *
 * <p>继承 {@link ResponseEntityExceptionHandler} 而不是只写几个 {@code @ExceptionHandler}：
 * 框架自己抛的 404/405/415 不经过业务 handler，只接业务异常会让同一个接口出现两套错误体
 * （业务 400 是问题详情，框架 404 是 Spring 默认的英文 {@code timestamp/status/error/path}）。
 *
 * <p>三个入口：{@code IllegalArgumentException} → 400（入参不合法）、
 * {@code NoSuchElementException} → 404（要看的资源本部署没有）、其余 → 500。
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleIllegalArgument(IllegalArgumentException exception) {
        String detail = exception.getMessage() == null || exception.getMessage().isBlank()
                ? "请求参数不合法"
                : exception.getMessage();
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(400), detail);
        problem.setTitle("请求参数不合法");
        return problem;
    }

    /**
     * 「资源不存在」既包括路径写错（框架侧），也包括这种"本部署没启用该能力"（业务侧）。
     * 后者由 Controller 抛 {@code NoSuchElementException} 表达，这里统一成 404 + 中文 detail。
     */
    @ExceptionHandler(NoSuchElementException.class)
    public ProblemDetail handleNotFound(NoSuchElementException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(404), exception.getMessage());
        problem.setTitle("资源不存在");
        return problem;
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception exception) {
        log.error("未预期的异常", exception);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(500), "服务内部错误");
        problem.setTitle("服务端错误");
        return problem;
    }

    /**
     * 框架 4xx 的兜底：父类默认用英文原因短语（{@code Not Found}、{@code Method Not Allowed}），
     * 与业务 400 的中文 title 混在一起，前端得维护两套映射，所以在这里改成同一套中文。
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception exception, Object body, HttpHeaders headers,
            HttpStatusCode statusCode, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(statusCode, detailOf(statusCode));
        problem.setTitle(titleOf(statusCode));
        return ResponseEntity.status(statusCode).headers(headers).body(problem);
    }

    private static String titleOf(HttpStatusCode statusCode) {
        return switch (statusCode.value()) {
            case 400 -> "请求参数不合法";
            case 404 -> "资源不存在";
            case 405 -> "请求方法不支持";
            case 406 -> "无法满足 Accept";
            case 415 -> "Content-Type 不支持";
            default -> statusCode.is5xxServerError() ? "服务端错误" : "请求无法完成";
        };
    }

    private static String detailOf(HttpStatusCode statusCode) {
        return switch (statusCode.value()) {
            case 404 -> "资源不存在：该路径没有对应的接口";
            case 405 -> "请求方法不支持：本模块的端点只接受 GET";
            case 406 -> "Accept 无法满足：该路径只提供 application/json";
            case 415 -> "Content-Type 不支持：本模块的端点不接受请求体";
            default -> "请求未能完成：HTTP " + statusCode.value();
        };
    }
}