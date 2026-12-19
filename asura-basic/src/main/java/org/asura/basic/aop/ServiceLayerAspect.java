package org.asura.basic.aop;

import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.AfterThrowing;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.aspectj.lang.annotation.Pointcut;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** 粗粒度切面：拦整个 {@link SampleService} 的所有方法 */
@Slf4j
@Component
@Aspect
@Order(-100)
public class ServiceLayerAspect {

    @Pointcut("execution(* org.asura.basic.aop.SampleService.*(..))")
    private void serviceLayer() {
    }

    @Before("serviceLayer()")
    public void before() {
        log.debug("[AOP-S1] ServiceLayer 进入");
    }

    @AfterReturning("serviceLayer()")
    public void afterReturning() {
        log.debug("[AOP-S1] ServiceLayer 正常返回");
    }

    @AfterThrowing("serviceLayer()")
    public void afterThrowing() {
        log.debug("[AOP-S1] ServiceLayer 抛异常");
    }
}
