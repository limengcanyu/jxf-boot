package org.asura.basic.aop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;

/**
 * 四个切面的通知是否真的被调用（不启动 Spring，用 {@link AspectJProxyFactory} 手工织入）。
 *
 * <p>为什么不用 {@code @SpringBootTest}：切点表达式、通知绑定、{@code args(...)} 参数名匹配
 * 这些都跟容器无关，纯代理就能验证；启动容器只会让失败原因更难定位。
 * 容器内顺序与真实请求链路由 {@code AspectOrderIT} 覆盖。</p>
 */
class AspectAdviceUnitTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger("org.asura.basic");
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private Level originalLevel;

    @BeforeEach
    void attachAppender() {
        originalLevel = logger.getLevel();
        // 单测不加载 application.yml（那里把 org.asura.basic 设成 DEBUG），这里手动打开
        logger.setLevel(Level.DEBUG);
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void detachAppender() {
        logger.detachAppender(appender);
        logger.setLevel(originalLevel);
    }

    private List<String> messages() {
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    private SampleController controllerProxy(SampleService sampleService) {
        AspectJProxyFactory factory = new AspectJProxyFactory(new SampleController(sampleService));
        factory.addAspect(new ControllerLayerAspect());
        factory.addAspect(new ControllerMethodAspect());
        factory.setProxyTargetClass(true);
        return factory.getProxy();
    }

    private SampleService serviceProxy() {
        AspectJProxyFactory factory = new AspectJProxyFactory(new SampleServiceImpl());
        factory.addAspect(new ServiceLayerAspect());
        factory.addAspect(new ServiceMethodAspect());
        factory.setProxyTargetClass(true);
        return factory.getProxy();
    }

    @Test
    @DisplayName("Controller 层切面：进入、around 前后、正常返回都执行，且返回值不被切面改掉")
    void controllerLayerAdvice() {
        // 让 service 返回与真实实现一致的文案，便于断言切面没有改写结果
        SampleController proxy = controllerProxy(new SampleServiceImpl());

        assertThat(proxy.compute("t1", "c1", "2020-01").data()).isEqualTo("compute successfully");

        assertThat(messages())
                .contains("[AOP-L1] ControllerLayer 进入")
                .contains("[AOP-L1] ControllerLayer around 前置")
                .contains("[AOP-L1] ControllerLayer around 返回值：ApiResult[code=200, msg=操作成功, data=compute successfully]")
                .contains("[AOP-L1] ControllerLayer 正常返回");
    }

    @Test
    @DisplayName("Controller 方法切面：args(...) 绑定到三个业务参数，正常返回时参数可见")
    void controllerMethodAdviceBindsArgs() {
        SampleController proxy = controllerProxy(new SampleServiceImpl());

        proxy.compute("tenant_001", "company_001", "2020-01");

        assertThat(messages())
                .contains("[AOP-L2] compute 参数 tenantId=tenant_001 companyId=company_001 salaryMonth=2020-01")
                .contains("[AOP-L2] compute 正常返回 tenantId=tenant_001 companyId=company_001 salaryMonth=2020-01")
                .contains("[AOP-L2] compute around 返回值：ApiResult[code=200, msg=操作成功, data=compute successfully]");
    }

    @Test
    @DisplayName("Controller 层与方法切面的 AfterThrowing：service 抛异常时两组都打，异常继续向上抛")
    void controllerThrowingAdvice() {
        SampleController proxy = controllerProxy(new SampleServiceImpl());

        assertThatThrownBy(() -> proxy.computeError("t1", "c1", "2020-01"))
                .isInstanceOf(IllegalStateException.class);

        assertThat(messages())
                .contains("[AOP-L2] compute 抛异常 tenantId=t1 companyId=c1 salaryMonth=2020-01")
                .contains("[AOP-L1] ControllerLayer 抛异常");
    }

    @Test
    @DisplayName("Service 层切面：进入、正常返回都执行")
    void serviceLayerAdvice() {
        SampleService proxy = serviceProxy();

        assertThat(proxy.compute()).isEqualTo("compute successfully");

        assertThat(messages())
                .contains("[AOP-S1] ServiceLayer 进入")
                .contains("[AOP-S1] ServiceLayer 正常返回")
                .contains("[AOP-S2] SampleService.compute 进入")
                .contains("[AOP-S2] SampleService.compute 正常返回");
    }

    @Test
    @DisplayName("Service 层切面的 AfterThrowing：异常冒泡前两组都收到通知")
    void serviceThrowingAdvice() {
        SampleService proxy = serviceProxy();

        assertThatThrownBy(proxy::computeAndFail).isInstanceOf(IllegalStateException.class);

        assertThat(messages())
                .contains("[AOP-S1] ServiceLayer 抛异常")
                .contains("[AOP-S2] SampleService.compute 抛异常");
    }
}