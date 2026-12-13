package org.asura.postgresql.web;

import org.asura.postgresql.exception.CompanyHasEmployeesException;
import org.asura.postgresql.exception.CompanyNotFoundException;
import org.asura.postgresql.exception.EmployeeNotFoundException;
import org.asura.postgresql.exception.OptimisticLockConflictException;
import org.asura.postgresql.exception.SalaryBudgetExceededException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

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

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception e) {
        log.error("未预期异常", e);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "服务内部错误", "请稍后重试或联系管理员");
    }

    private ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail == null ? title : detail);
        problem.setTitle(title);
        return problem;
    }
}