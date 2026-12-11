package org.asura.basic.aop;

import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.AfterThrowing;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.aspectj.lang.annotation.Pointcut;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 粗粒度切面：拦整个 {@link SampleController} 的<b>所有</b>方法。
 *
 * <p>命名从 {@code ControllerAspect} 改成 {@code *LayerAspect}，与 {@link ControllerMethodAspect}
 * 区分开——一个按"层"切、一个按"具体方法 + 参数"切，原来的名字看不出这点差别。
 *
 * <p>{@code @Order(-100)} 表示它比 {@link ControllerMethodAspect}（-50）更靠外层：
 * 同一批通知的 order 值越小越在外，进入时先执行、返回时后执行。
 * 原来两个切面都是 {@code -100}，谁先谁后不确定。
 */
@Slf4j
@Component
@Aspect
@Order(-100)
public class ControllerLayerAspect {

    @Pointcut("execution(* org.asura.basic.aop.SampleController.*(..))")
    private void controllerLayer() {
    }

    @Before("controllerLayer()")
    public void before() {
        log.debug("[AOP-L1] ControllerLayer 进入");
    }

    @AfterReturning("controllerLayer()")
    public void afterReturning() {
        log.debug("[AOP-L1] ControllerLayer 正常返回");
    }

    @AfterThrowing("controllerLayer()")
    public void afterThrowing() {
        log.debug("[AOP-L1] ControllerLayer 抛异常");
    }

    @Around("controllerLayer()")
    public Object around(ProceedingJoinPoint pjp) throws Throwable {
        log.debug("[AOP-L1] ControllerLayer around 前置");
        Object result = pjp.proceed();
        log.debug("[AOP-L1] ControllerLayer around 返回值：{}", result);
        return result;
    }
}
