package org.asura.basic.aop;

import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.AfterThrowing;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.aspectj.lang.annotation.Pointcut;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 细粒度切面：拦 {@code SampleService} 的 {@code compute*} 两个方法。
 * <p>
 * 写成 {@code compute(..)} 时只覆盖正常路径，异常方法 {@code computeAndFail} 的
 * {@code @AfterThrowing} 永远不会触发——演示里那条通知等于不存在。
 */
@Slf4j
@Component
@Aspect
@Order(-50)
public class ServiceMethodAspect {

    @Pointcut("execution(* org.asura.basic.aop.SampleService.compute*(..))")
    private void computeMethod() {
    }

    @Before("computeMethod()")
    public void before() {
        log.debug("[AOP-S2] SampleService.compute 进入");
    }

    @AfterReturning("computeMethod()")
    public void afterReturning() {
        log.debug("[AOP-S2] SampleService.compute 正常返回");
    }

    @AfterThrowing("computeMethod()")
    public void afterThrowing() {
        log.debug("[AOP-S2] SampleService.compute 抛异常");
    }
}
