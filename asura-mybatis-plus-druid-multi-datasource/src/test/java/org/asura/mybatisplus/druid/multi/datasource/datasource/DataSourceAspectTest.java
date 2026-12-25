package org.asura.mybatisplus.druid.multi.datasource.datasource;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotationUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 切库切面：进入方法前压栈、退出（含异常）出栈，以及注解解析不到时的明确报错。
 */
class DataSourceAspectTest {

    @AfterEach
    void tearDown() {
        DataSourceContext.clear();
    }

    @Test
    @DisplayName("被注解的方法在目标库上下文中执行，返回后上下文清空")
    void switchesAndRestores() {
        Target proxy = proxy();

        assertThat(proxy.onOrder()).isEqualTo("ORDER");

        assertThat(DataSourceContext.current()).isNull();
    }

    @Test
    @DisplayName("方法抛异常也要出栈，不能把线程留在别的库上")
    void restoresAfterException() {
        Target proxy = proxy();

        assertThatThrownBy(proxy::fail).isInstanceOf(IllegalStateException.class);

        assertThat(DataSourceContext.current()).isNull();
    }

    @Test
    @DisplayName("嵌套调用：内层切库结束后回到外层库")
    void nestedCallsRestoreOuterDatabase() {
        Target proxy = proxy();
        DataSourceContext.push(Database.USER);
        try {
            assertThat(proxy.onOrder()).isEqualTo("ORDER");
            assertThat(DataSourceContext.current()).isEqualTo(Database.USER);
        } finally {
            DataSourceContext.clear();
        }
    }

    @Test
    @DisplayName("注解解析不到时抛 IllegalStateException，而不是静默用默认库")
    void missingAnnotationFailsLoudly() throws Exception {
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        when(joinPoint.getSignature()).thenReturn(signature);
        when(signature.getMethod()).thenReturn(Target.class.getMethod("plain"));
        when(joinPoint.getTarget()).thenReturn(new Target());

        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(
                new DataSourceAspect(), "resolveAnnotation", joinPoint))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("@UseDataSource");
    }

    @Test
    @DisplayName("切面 order 必须早于事务拦截器，但不能抢 ExposeInvocationInterceptor 的位置")
    void aspectOrderStaysBetweenInvocationExposerAndTransactionInterceptor() {
        org.springframework.core.annotation.Order order =
                AnnotationUtils.findAnnotation(DataSourceAspect.class, org.springframework.core.annotation.Order.class);

        assertThat(order).isNotNull();
        // 抢到 HIGHEST_PRECEDENCE 会和 ExposeInvocationInterceptor(+1) 冲突，注解参数绑定直接崩
        assertThat(order.value()).isGreaterThan(Ordered.HIGHEST_PRECEDENCE);
        // 又必须远早于事务拦截器（LOWEST_PRECEDENCE），切库才能发生在取连接之前
        assertThat(order.value()).isLessThan(Ordered.LOWEST_PRECEDENCE);
    }

    private Target proxy() {
        AspectJProxyFactory factory = new AspectJProxyFactory(new Target());
        factory.setProxyTargetClass(true);
        factory.addAspect(new DataSourceAspect());
        return factory.getProxy();
    }

    /**
     * 注解写在实现类方法上、代理看到的是接口方法——这是 Spring 里最常见的形态。
     * 只查接口方法会漏，必须先按"最具体方法"（实现类）找。
     */
    @Test
    @DisplayName("注解只标在实现类方法上、而代理是接口代理时也要认出来")
    void annotationOnImplementationMethodIsFoundThroughInterfaceProxy() {
        AspectJProxyFactory factory = new AspectJProxyFactory(new PortImpl());
        factory.setInterfaces(Port.class);
        factory.addAspect(new DataSourceAspect());

        Port proxy = factory.getProxy();

        assertThat(proxy.current()).isEqualTo("ORDER");
        assertThat(DataSourceContext.current()).isNull();
    }

    interface Port {
        String current();
    }

    static class PortImpl implements Port {

        @Override
        @UseDataSource(Database.ORDER)
        public String current() {
            return String.valueOf(DataSourceContext.current());
        }
    }

    /** 只用来挂注解的示例目标。 */
    static class Target {

        @UseDataSource(Database.ORDER)
        public String onOrder() {
            return String.valueOf(DataSourceContext.current());
        }

        @UseDataSource(Database.USER)
        public void fail() {
            throw new IllegalStateException("业务失败");
        }

        public String plain() {
            return "plain";
        }
    }

}