package org.asura.example;

import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.springframework.stereotype.Component;

import java.util.Arrays;

/**
 * 控制器方法出入参日志切面。
 *
 * <p>原实现三个问题：{@code @Component} 被注释掉，切面根本没生效；切点写的是
 * {@code com.spring.boot.example..*}（作者旧项目包名），就算启用也一个方法都匹配不到；
 * 异常分支用 {@code log.info} 打堆栈，级别不对。另外 {@code arg.toString()} 遇到 null 参数会 NPE。
 */
@Slf4j
@Aspect
@Component
public class LogAspect {

    @Pointcut("execution(* org.asura.example..*Controller.*(..))")
    public void controllerMethods() {
    }

    @Around("controllerMethods()")
    public Object logAround(ProceedingJoinPoint joinPoint) throws Throwable {
        String method = joinPoint.getSignature().toShortString();
        log.info("-> {} 参数={}", method, Arrays.toString(joinPoint.getArgs()));
        long start = System.nanoTime();
        try {
            Object result = joinPoint.proceed();
            log.info("<- {} 耗时={}ms 返回值={}", method, elapsedMs(start), result);
            return result;
        } catch (Throwable e) {
            // 原来这里用 log.info，异常应该走 error 级别，否则日志告警规则抓不到
            log.error("<- {} 耗时={}ms 抛出 {}", method, elapsedMs(start), e.toString(), e);
            throw e;
        }
    }

    private long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }
}
