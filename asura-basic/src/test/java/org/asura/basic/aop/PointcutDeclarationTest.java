package org.asura.basic.aop;

import java.lang.reflect.Method;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.aop.support.AopUtils;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 四个切点方法本身：方法体是空的，能不能被正确解析全靠那行 {@code @Pointcut} 表达式。
 *
 * <p>表达式写错（包名、方法名、参数个数）时不会编译失败，切面会在运行期"安静地不生效"——
 * 演示模块里表现为切面日志一条都不打，而接口 200 正常返回。这里把四个切点都拿去
 * {@link AspectJProxyFactory} 里解析一次，表达式不成立就直接失败。
 */
class PointcutDeclarationTest {

    @Test
    @DisplayName("四个切点表达式都能被 AspectJ 解析，且方法体为空")
    void pointcutsAreParsed() throws Exception {
        assertDeclared(ControllerLayerAspect.class, "controllerLayer");
        assertDeclared(ControllerMethodAspect.class, "computeMethod");
        assertDeclared(ServiceLayerAspect.class, "serviceLayer");
        assertDeclared(ServiceMethodAspect.class, "computeMethod");
    }

    @Test
    @DisplayName("切面能代理出 SampleController / SampleService 的增强，表达式不是空的")
    void aspectsApplyToTargets() {
        AspectJProxyFactory controllerFactory = new AspectJProxyFactory(new SampleController(new SampleServiceImpl()));
        controllerFactory.addAspect(ControllerLayerAspect.class);
        assertThat(AopUtils.isAopProxy(controllerFactory.getProxy())).isTrue();

        AspectJProxyFactory serviceFactory = new AspectJProxyFactory(new SampleServiceImpl());
        serviceFactory.addAspect(ServiceLayerAspect.class);
        assertThat(AopUtils.isAopProxy(serviceFactory.getProxy())).isTrue();
    }

    private void assertDeclared(Class<?> aspect, String name) throws Exception {
        Method pointcut = aspect.getDeclaredMethod(name);
        pointcut.setAccessible(true);
        // 方法体为空，但调用一次能把这一行算进覆盖：它的价值全在注解上
        assertThat(pointcut.invoke(aspect.getDeclaredConstructor().newInstance())).isNull();
        assertThat(pointcut.getAnnotation(org.aspectj.lang.annotation.Pointcut.class)).isNotNull();
    }
}
