package org.asura.monitor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockStatic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.ApplicationContext;

/**
 * 上下文装配：三个自定义组件都要在，而且是唯一的。
 *
 * <p>用 {@link WebEnvironment#MOCK} 而不是 {@code RANDOM_PORT}——单测阶段不占端口、不起 Tomcat，
 * 真端点的验证交给 {@code DemoEndpointsIT} / {@code ProdExposureIT}。
 */
@SpringBootTest(webEnvironment = WebEnvironment.MOCK, properties = "spring.profiles.active=dev")
class AsuraMonitorApplicationTest {

	@Autowired
	private ApplicationContext context;

	@Test
	@DisplayName("自定义健康检查、InfoContributor、业务 controller 都被扫描到")
	void componentsAreRegistered() {
		assertThat(context.getBeansOfType(org.asura.monitor.health.DemoHealthIndicator.class)).hasSize(1);
		assertThat(context.getBeansOfType(org.asura.monitor.info.MonitorInfoContributor.class)).hasSize(1);
		assertThat(context.getBeansOfType(org.asura.monitor.controller.DemoController.class)).hasSize(1);
	}

	@Test
	@DisplayName("带 @SpringBootApplication，且能直接实例化")
	void declaresAnnotation() {
		assertThat(AsuraMonitorApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
		assertThat(new AsuraMonitorApplication()).isNotNull();
	}

	@Test
	@DisplayName("main 只做一件事：委托给 SpringApplication.run")
	void mainDelegatesToSpringApplication() {
		String[] args = {"--server.port=0"};

		try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
			AsuraMonitorApplication.main(args);

			spring.verify(() -> SpringApplication.run(eq(AsuraMonitorApplication.class), same(args)));
		}
	}

	@Test
	@DisplayName("MeterRegistry 由 Actuator 自动配置提供，controller 直接注入即可")
	void meterRegistryIsAutoConfigured() {
		assertThat(context.getBean(io.micrometer.core.instrument.MeterRegistry.class)).isNotNull();
	}
}