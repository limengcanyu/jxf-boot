package org.asura.basic.audit;

import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

/**
 * 操作审计切面：包住带 {@link OperationalAudit} 的方法，记录类型、耗时，慢调用额外告警。
 *
 * <p>原类名叫 {@code MultiTransactionStaticAop}——既不涉及多事务，也不是静态代理，
 * 就是一个"方法前后打日志 + 慢调用告警"的普通 {@code @Around}。
 *
 * <p>另外两个整改点：
 * <ul>
 *   <li>原来全程 {@code log.debug}，而 root 是 INFO —— 审计日志一条都看不到。
 *       操作审计是业务级事件，改 info；</li>
 *   <li>{@code costTimeLogging} 用 {@code flag} 区分正常/异常，展开成四个几乎一样的分支。
 *       合并成一个"结束方式 + 慢阈值"的判断。</li>
 * </ul>
 */
@Slf4j
@Aspect
@Component
public class OperationalAuditAspect {

    /** 超过这个耗时打 warn */
    private static final long SLOW_MILLIS = 1000;

    @Around("@annotation(operationalAudit)")
    public Object audit(ProceedingJoinPoint pjp, OperationalAudit operationalAudit) throws Throwable {
        String methodName = resolveName(pjp, operationalAudit);
        String typeName = operationalAudit.type().label();
        long begin = System.currentTimeMillis();

        try {
            Object result = pjp.proceed();
            report(methodName, typeName, "正常", System.currentTimeMillis() - begin);
            return result;
        } catch (Throwable ex) {
            report(methodName, typeName, "异常", System.currentTimeMillis() - begin);
            throw ex;
        }
    }

    private void report(String methodName, String typeName, String ending, long cost) {
        log.info("操作审计 方法：{} 类型：{} {}结束，耗时 {} 毫秒", methodName, typeName, ending, cost);
        if (cost > SLOW_MILLIS) {
            log.warn("操作审计 方法：{} 类型：{} {}结束，耗时超过 {} 毫秒（{}）",
                    methodName, typeName, ending, SLOW_MILLIS, cost);
        }
    }

    private String resolveName(ProceedingJoinPoint pjp, OperationalAudit audit) {
        if (!audit.name().isEmpty()) {
            return audit.name();
        }
        return pjp.getSignature().getDeclaringType().getSimpleName() + "." + pjp.getSignature().getName();
    }
}