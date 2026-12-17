package org.asura.security.web.exception;

import org.asura.security.exception.AccountNotFoundException;
import org.asura.security.exception.DuplicateUsernameException;
import org.asura.security.exception.SelfLockoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * 错误响应（RFC 9457）。
 * <p>
 * 只翻译自己的业务异常与认证异常，**没有 {@code Exception.class} 兜底**：
 * 一条兜底会把 404/405/400 全变成 500，还会把内部异常消息原文回给客户端
 * （"No static resource api/nope for request '/api/nope'." 这种）。
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(DuplicateUsernameException.class)
    public ProblemDetail handleDuplicateUsername(DuplicateUsernameException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problem.setTitle("用户名已存在");
        return problem;
    }

    @ExceptionHandler(AccountNotFoundException.class)
    public ProblemDetail handleAccountNotFound(AccountNotFoundException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        problem.setTitle("用户不存在");
        return problem;
    }

    /**
     * 自己禁自己 → 409。用 {@link org.springframework.http.HttpStatus#CONFLICT} 而不是 403：
     * 调用方有权限做这件事，只是这个参数组合会把系统锁死，属于"与当前状态冲突"。
     */
    @ExceptionHandler(SelfLockoutException.class)
    public ProblemDetail handleSelfLockout(SelfLockoutException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problem.setTitle("不能禁用当前账号");
        return problem;
    }

    /**
     * 用户名错与密码错回同一句话：一旦分开，接口就变成了"用户名枚举器"。
     */
    @ExceptionHandler(BadCredentialsException.class)
    public ProblemDetail handleBadCredentials(BadCredentialsException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, "用户名或密码不正确");
        problem.setTitle("登录失败");
        return problem;
    }

    /**
     * 账号被禁用是 403 而不是 401：凭据本身是对的，是这个人被禁止进入。
     * 前端据此显示"账号已停用，请联系管理员"，而不是"密码错误"。
     */
    @ExceptionHandler(DisabledException.class)
    public ProblemDetail handleDisabled(DisabledException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, "该账号已被禁用");
        problem.setTitle("账号不可用");
        return problem;
    }

    @ExceptionHandler(AuthenticationException.class)
    public ProblemDetail handleAuthentication(AuthenticationException ex) {
        log.warn("认证失败：{}", ex.getMessage());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, "认证失败，请重新登录");
        problem.setTitle("认证失败");
        return problem;
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
                                                                   HttpHeaders headers,
                                                                   HttpStatusCode status,
                                                                   WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "请求体无法解析，请检查 JSON 格式与字段类型");
        problem.setTitle("请求体格式错误");
        return ResponseEntity.status(status).headers(headers).body(problem);
    }

    /**
     * 校验失败要告诉调用方是哪一项错了，只回一个 400 等于让人猜。
     */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
                                                                   HttpHeaders headers,
                                                                   HttpStatusCode status,
                                                                   WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "请求参数校验未通过");
        problem.setTitle("参数校验失败");
        problem.setProperty("errors", ex.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .toList());
        return ResponseEntity.status(status).headers(headers).body(problem);
    }
}