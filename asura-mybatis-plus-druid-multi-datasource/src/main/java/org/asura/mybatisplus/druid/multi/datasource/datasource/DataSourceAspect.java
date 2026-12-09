package org.asura.mybatisplus.druid.multi.datasource.datasource;

import java.lang.reflect.Method;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.aop.support.AopUtils;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 切库切面。
 *
 * <p>{@code @Order(Ordered.HIGHEST_PRECEDENCE)} 是必须的：事务拦截器的 order 是
 * {@code Ordered.LOWEST_PRECEDENCE}，只有当本切面比它更外层，切库才会发生在
 * “事务向连接池取连接”之前。
 *
 * <p>注解不是靠 {@code @annotation(useDataSource)} 参数绑定拿的，而是从
 * {@link MethodSignature} 反射读取。Spring 7 下把注解实例作为 advice 形参会踩到
 * {@code Required to bind 2 arguments, but only bound 1 (JoinPointMatch was NOT bound in invocation)}，
 * 单形参 + 反射取注解是最稳的写法。
 */
@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class DataSourceAspect {

    @Around("@annotation(org.asura.mybatisplus.druid.multi.datasource.datasource.UseDataSource)")
    public Object switchDataSource(ProceedingJoinPoint joinPoint) throws Throwable {
        UseDataSource useDataSource = resolveAnnotation(joinPoint);
        DataSourceContext.push(useDataSource.value());
        try {
            return joinPoint.proceed();
        } finally {
            DataSourceContext.poll();
        }
    }

    private UseDataSource resolveAnnotation(ProceedingJoinPoint joinPoint) {
        Method method = ((MethodSignature) joinPoint.getSignature()).getMethod();
        Class<?> targetClass = joinPoint.getTarget().getClass();
        Method specificMethod = AopUtils.getMostSpecificMethod(method, targetClass);
        UseDataSource annotation =
                AnnotatedElementUtils.findMergedAnnotation(specificMethod, UseDataSource.class);
        if (annotation == null) {
            annotation = AnnotatedElementUtils.findMergedAnnotation(method, UseDataSource.class);
        }
        if (annotation == null) {
            throw new IllegalStateException("方法 " + specificMethod + " 上没有 @UseDataSource");
        }
        return annotation;
    }
}
