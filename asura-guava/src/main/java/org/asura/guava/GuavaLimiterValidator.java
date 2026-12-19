package org.asura.guava;

import lombok.extern.slf4j.Slf4j;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;

/**
 * 启动时校验 {@code @GuavaLimiter} 的参数，让配置错误在启动阶段就暴露。
 *
 * <p>不校验的话，{@code permitsPerSecond = 0} 要等第一次流量进来、走到
 * {@code RateLimiter.create(0)} 才抛 {@code IllegalArgumentException}——在 HTTP 层表现为 500，
 * 看起来像"服务有 bug"，而不是"注解配错了"。部署时起不来，比跑起来再拒服务体面得多。
 */
@Slf4j
@Component
public class GuavaLimiterValidator implements SmartInitializingSingleton {

    private final ApplicationContext context;

    public GuavaLimiterValidator(ApplicationContext context) {
        this.context = context;
    }

    @Override
    public void afterSingletonsInstantiated() {
        context.getBeansWithAnnotation(RestController.class)
                .forEach(this::validate);
        log.info("@GuavaLimiter 参数校验通过");
    }

    /**
     * 校验一个 Bean 上所有带注解的方法。
     *
     * @throws IllegalStateException 参数非法，直接让容器启动失败
     */
    void validate(String beanName, Object bean) {
        for (Method method : AopUtils.getTargetClass(bean).getMethods()) {
            GuavaLimiter limiter = method.getAnnotation(GuavaLimiter.class);
            if (limiter == null) {
                continue;
            }
            String where = beanName + "#" + method.getName();
            if (!(limiter.permitsPerSecond() > 0)) {
                throw new IllegalStateException(
                        "@GuavaLimiter.permitsPerSecond 必须大于 0（" + where + " = " + limiter.permitsPerSecond() + "）");
            }
            if (limiter.timeout() < 0) {
                throw new IllegalStateException(
                        "@GuavaLimiter.timeout 不能为负数（" + where + " = " + limiter.timeout() + "）");
            }
        }
    }
}
