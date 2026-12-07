package org.asura.guava;

import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;

/**
 * 基于注解的限流切面：不同接口用不同 key，互不影响。
 *
 * 拿不到令牌时抛 RateLimitExceededException，由全局异常处理器转 429，
 * 不直接操作 HttpServletResponse——切面里写响应体会绕开统一的错误格式。
 */
@Slf4j
@Aspect
@Component
public class GuavaLimiterAop {

    private final GuavaRateLimiterRegistry registry;

    public GuavaLimiterAop(GuavaRateLimiterRegistry registry) {
        this.registry = registry;
    }

    @Around("@annotation(org.asura.guava.GuavaLimiter)")
    public Object around(ProceedingJoinPoint joinPoint) throws Throwable {
        Method method = ((MethodSignature) joinPoint.getSignature()).getMethod();
        GuavaLimiter limiter = method.getAnnotation(GuavaLimiter.class);
        if (limiter == null) {
            return joinPoint.proceed();
        }

        // key 为空时退化成"类名#方法名"，避免所有未显式指定 key 的接口共用一个桶
        String key = limiter.key().isBlank()
                ? method.getDeclaringClass().getSimpleName() + "#" + method.getName()
                : limiter.key();

        boolean acquired = registry.tryAcquire(key, limiter.permitsPerSecond(),
                limiter.timeout(), limiter.timeunit());
        if (!acquired) {
            log.warn("限流命中 key={} msg={}", key, limiter.msg());
            throw new RateLimitExceededException(limiter.msg());
        }
        return joinPoint.proceed();
    }
}
