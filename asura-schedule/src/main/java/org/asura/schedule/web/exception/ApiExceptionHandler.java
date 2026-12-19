package org.asura.schedule.web.exception;

import org.asura.schedule.exception.JobNotRegisteredException;
import org.asura.schedule.exception.JobNotScheduledException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 错误响应（RFC 9457）。
 * <p>
 * 只翻译自己的业务异常。框架异常交给 {@code ResponseEntityExceptionHandler}，
 * 一条 {@code Exception.class} 兜底会把 400/404 全变成 500，也会把真实故障藏进"未知错误"。
 */
@RestControllerAdvice
public class ApiExceptionHandler {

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
}