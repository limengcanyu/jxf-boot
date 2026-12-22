package org.asura.postgresql.web;

import java.util.ArrayList;
import java.util.List;
import org.asura.postgresql.exception.CompanyHasEmployeesException;
import org.asura.postgresql.exception.CompanyNotFoundException;
import org.asura.postgresql.exception.EmployeeNotFoundException;
import org.asura.postgresql.exception.OptimisticLockConflictException;
import org.asura.postgresql.exception.SalaryBudgetExceededException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponse;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 统一异常出口，返回 RFC 9457 的 {@code application/problem+json}。
 *
 * <p>不要把异常堆栈直接返回给前端：既泄露实现细节，也让前端无法区分业务错误与系统故障。</p>
 */
@Slf4j
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler({CompanyNotFoundException.class, EmployeeNotFoundException.class})
    public ProblemDetail handleNotFound(RuntimeException e) {
        return problem(HttpStatus.NOT_FOUND, "资源不存在", e.getMessage());
    }

    @ExceptionHandler({CompanyHasEmployeesException.class, OptimisticLockConflictException.class,
            SalaryBudgetExceededException.class})
    public ProblemDetail handleConflict(RuntimeException e) {
        return problem(HttpStatus.CONFLICT, "操作冲突", e.getMessage());
    }

    @ExceptionHandler(DuplicateKeyException.class)
    public ProblemDetail handleDuplicateKey(DuplicateKeyException e) {
        log.warn("唯一键冲突: {}", e.getMostSpecificCause().getMessage());
        return problem(HttpStatus.CONFLICT, "数据重复", "同名记录已存在");
    }

    /**
     * 列宽不够、非空约束、外键指向不存在的记录——数据本身不合法。
     *
     * <p>这是客户端送来的数据有问题，不是服务端故障。落到 {@link #handleUnexpected} 会变成 500：
     * 客户端不知道要改什么，监控里还会攒出一堆假告警。</p>
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail handleDataIntegrity(DataIntegrityViolationException e) {
        log.warn("数据不满足约束: {}", e.getMostSpecificCause().getMessage());
        return problem(HttpStatus.BAD_REQUEST, "数据不满足约束", "字段长度超限、必填项为空或引用了不存在的记录");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException e) {
        String detail = e.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .reduce((a, b) -> a + "; " + b)
                .orElse("参数不合法");
        return problem(HttpStatus.BAD_REQUEST, "参数校验失败", detail);
    }

    /**
     * 请求本身不合法（缺必填参数、参数类型不对、JSON 解析失败）。
     *
     * <p>这三类是客户端的问题，必须回 400。若落到下面的 {@code Exception.class} 兜底，
     * 客户端会以为服务端坏了，日志里也会混入大量"假告警"。</p>
     */
    @ExceptionHandler({MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class})
    public ProblemDetail handleBadRequest(Exception e) {
        String detail = switch (e) {
            case MissingServletRequestParameterException missing ->
                    "缺少必填参数: " + missing.getParameterName();
            case MethodArgumentTypeMismatchException mismatch ->
                    "参数类型不正确: " + mismatch.getName();
            default -> "请求体格式不正确";
        };
        return problem(HttpStatus.BAD_REQUEST, "请求参数不合法", detail);
    }

    /**
     * 方法参数级校验失败：{@code List<@Valid X>} 的元素约束、{@code @Min} 这类直接写在参数上的约束。
     *
     * <p>Spring 7 把这类失败抛成 {@link HandlerMethodValidationException}（自带 400），
     * 一旦落到 {@link #handleUnexpected} 就会被改写成 500——客户端明明传错了数据，却收到"服务端故障"。
     * {@link MethodArgumentNotValidException} 处理的是 {@code @RequestBody} 内部的字段，
     * 两者是不同的入口，缺了这条就会出现"单条创建 400、批量导入 500"的割裂。</p>
     */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ProblemDetail handleMethodValidation(HandlerMethodValidationException e) {
        return problem(HttpStatus.BAD_REQUEST, "参数校验失败", validationDetail(e));
    }

    /**
     * 路径不存在。
     *
     * <p>下面 {@link #handleUnexpected} 里已经有一条"框架 4xx 原样转发"的兜底，状态码本来就不会错；
     * 这里再显式接一次，是为了把文案统一成中文、并说清是哪个路径——兜底转发只能拿到 Spring 的英文
     * detail（{@code No static resource no-such.}），同一个接口树的错误文案中英混排，前端要分两套展示。</p>
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ProblemDetail handleNoResource(NoResourceFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "路径不存在", "路径不存在: /" + e.getResourcePath());
    }

    /** 方法不支持，例如拿 DELETE 打只接受 GET 的集合路径 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ProblemDetail handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        String supported = e.getSupportedHttpMethods() == null
                ? "未知" : e.getSupportedHttpMethods().toString();
        return problem(HttpStatus.METHOD_NOT_ALLOWED, "请求方法不支持",
                "请求方法不支持: " + e.getMethod() + "，该路径支持: " + supported);
    }

    /** Content-Type 不支持，例如拿 text/plain 往 JSON 接口里发 */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ProblemDetail handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        return problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Content-Type 不支持",
                "Content-Type 不支持: " + e.getContentType() + "，请用 application/json");
    }

    /**
     * 兜底。
     *
     * <p>先看异常是不是 Spring MVC 自己的"客户端错误"（404/405/415 已在上面的三条显式 handler 里处理，
     * 这里管剩下那些实现了 {@link ErrorResponse} 的 4xx，例如 406 内容协商失败）：这些状态码本来就是对的，
     * 一律改写成 500 只会让调用方误判成服务端故障，监控里也会多出一批假告警。
     * 真正的未知异常才记 error 日志并回 500。</p>
     */
    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception e) {
        if (e instanceof ErrorResponse errorResponse && errorResponse.getStatusCode().is4xxClientError()) {
            // ProblemDetail 的 title 有状态码兜底（405 → "Method Not Allowed"），不会是 null
            ProblemDetail body = errorResponse.getBody();
            return problem(errorResponse.getStatusCode(), body.getTitle(), body.getDetail());
        }
        log.error("未预期异常", e);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "服务内部错误", "请稍后重试或联系管理员");
    }

    /** 把每个参数的每条约束消息拼成一行，例如 {@code requests: 公司名称不能为空} */
    private static String validationDetail(HandlerMethodValidationException e) {
        List<String> messages = new ArrayList<>();
        for (ParameterValidationResult result : e.getParameterValidationResults()) {
            MethodParameter parameter = result.getMethodParameter();
            String name = parameter == null ? null : parameter.getParameterName();
            for (MessageSourceResolvable error : result.getResolvableErrors()) {
                String message = error.getDefaultMessage() == null ? "参数不合法" : error.getDefaultMessage();
                messages.add(name == null ? message : name + ": " + message);
            }
        }
        return messages.isEmpty() ? "参数不合法" : String.join("; ", messages);
    }

    private ProblemDetail problem(HttpStatusCode status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail == null ? title : detail);
        problem.setTitle(title);
        return problem;
    }
}