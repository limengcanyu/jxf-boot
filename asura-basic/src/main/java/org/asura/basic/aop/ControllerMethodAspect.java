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
 * 细粒度切面：只拦 {@code SampleController.compute}，并借 {@code args(...)} 把三个业务参数取出来。
 *
 * <p>整改前 {@code doComputeBeforeAdvice} 声明成 {@code @Before} 却 {@code return String}——
 * {@code @Before} 的返回值 Spring 直接丢弃，看着像"能改返回值"其实什么也不做。改回 void。
 *
 * <p>{@code @Order(-50)}：在 {@link ControllerLayerAspect}（-100）里面，进的时候后执行。
 *
 * <p>切点是 {@code compute*(..)} 而不是 {@code compute(..)}：正常与异常两个端点
 * （{@code /aop/compute} 与 {@code /aop/compute/error}）参数签名一致，
 * 都要能被同一组通知拦住 —— 只写 {@code compute} 时，异常端点的 {@code @AfterThrowing}
 * 永远不会触发，注释里"两组切面都会看到异常"就成了空话。
 */
@Slf4j
@Component
@Aspect
@Order(-50)
public class ControllerMethodAspect {

    @Pointcut("execution(* org.asura.basic.aop.SampleController.compute*(..))")
    private void computeMethod() {
    }

    @Before(value = "computeMethod() && args(tenantId, companyId, salaryMonth)",
            argNames = "tenantId,companyId,salaryMonth")
    public void before(String tenantId, String companyId, String salaryMonth) {
        log.debug("[AOP-L2] compute 参数 tenantId={} companyId={} salaryMonth={}",
                tenantId, companyId, salaryMonth);
    }

    @AfterReturning(value = "computeMethod() && args(tenantId, companyId, salaryMonth)",
            argNames = "tenantId,companyId,salaryMonth")
    public void afterReturning(String tenantId, String companyId, String salaryMonth) {
        log.debug("[AOP-L2] compute 正常返回 tenantId={} companyId={} salaryMonth={}",
                tenantId, companyId, salaryMonth);
    }

    @AfterThrowing(value = "computeMethod() && args(tenantId, companyId, salaryMonth)",
            argNames = "tenantId,companyId,salaryMonth")
    public void afterThrowing(String tenantId, String companyId, String salaryMonth) {
        log.debug("[AOP-L2] compute 抛异常 tenantId={} companyId={} salaryMonth={}",
                tenantId, companyId, salaryMonth);
    }

    @Around(value = "computeMethod() && args(tenantId, companyId, salaryMonth)",
            argNames = "pjp,tenantId,companyId,salaryMonth")
    public Object around(ProceedingJoinPoint pjp, String tenantId, String companyId, String salaryMonth)
            throws Throwable {
        log.debug("[AOP-L2] compute around 前置");
        Object result = pjp.proceed();
        log.debug("[AOP-L2] compute around 返回值：{}", result);
        return result;
    }
}
