package org.asura.redisson.lock;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.expression.EvaluationContext;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;
import java.time.Duration;

/**
 * {@link DistributedLock} 的切面实现。
 *
 * <p>注意：AOP 只对"外部调用"生效。同一个类里 {@code this.method()} 不会走代理，注解失效，
 * 需要拆到另一个 Bean 或注入自身代理。</p>
 */
@Aspect
@Component
public class DistributedLockAspect {

    private final DistributedLockService lockService;
    private final ParameterNameDiscoverer parameterNameDiscoverer = new DefaultParameterNameDiscoverer();
    private final ExpressionParser expressionParser = new SpelExpressionParser();

    public DistributedLockAspect(DistributedLockService lockService) {
        this.lockService = lockService;
    }

    @Around("@annotation(distributedLock)")
    public Object around(ProceedingJoinPoint joinPoint, DistributedLock distributedLock) throws Throwable {
        String lockKey = resolveKey(joinPoint, distributedLock);
        Duration waitTime = Duration.ofSeconds(distributedLock.waitTimeSeconds());
        Duration leaseTime = Duration.ofSeconds(distributedLock.leaseTimeSeconds());

        if (!lockService.tryLock(lockKey, waitTime, leaseTime)) {
            throw new LockAcquisitionException(lockKey, waitTime);
        }
        try {
            return joinPoint.proceed();
        } finally {
            lockService.unlock(lockKey);
        }
    }

    String resolveKey(ProceedingJoinPoint joinPoint, DistributedLock distributedLock) {
        String expression = distributedLock.key();
        if (expression == null || expression.isBlank()) {
            MethodSignature signature = (MethodSignature) joinPoint.getSignature();
            return signature.getDeclaringType().getSimpleName() + "#" + signature.getName();
        }
        Method method = ((MethodSignature) joinPoint.getSignature()).getMethod();
        EvaluationContext context = new MethodBasedEvaluationContext(
                null, method, joinPoint.getArgs(), parameterNameDiscoverer);
        String resolved = expressionParser.parseExpression(expression).getValue(context, String.class);
        if (resolved == null || resolved.isBlank()) {
            throw new IllegalArgumentException("@DistributedLock 解析出的 key 为空: " + expression);
        }
        return resolved;
    }
}