package org.asura.log.config;

import java.util.List;

import org.asura.log.interceptor.RequestMonitorInterceptor;
import org.asura.log.metrics.RequestMetrics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.servlet.config.annotation.InterceptorRegistration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 注册路径写错的后果很隐蔽：少了 {@code /actuator/**} 的排除，Prometheus 每次抓取都会
 * 被自己统计一遍，慢请求告警和耗时曲线一起被污染。
 *
 * <p>Spring 没有对外暴露注册结果的读接口（{@code getInterceptors()} 是 protected），
 * 这里按字段读，属于对框架内部结构的依赖，升级 Spring 时如果失败应优先怀疑框架改名。
 */
class WebConfigTest {

	private final RequestMetrics metrics = mock(RequestMetrics.class);

	private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);

	@Test
	@DisplayName("拦截器 Bean 就是构造器里建的那一个，重复取不新建")
	void exposesSameInterceptorInstance() {
		WebConfig config = new WebConfig(metrics, publisher, 500, false);

		RequestMonitorInterceptor interceptor = config.requestMonitorInterceptor();

		assertThat(interceptor).isNotNull().isSameAs(config.requestMonitorInterceptor());
	}

	@Test
	@DisplayName("拦截 /** 但排除 /actuator/** 与 /error")
	@SuppressWarnings("unchecked")
	void registersPathsAndExclusions() {
		WebConfig config = new WebConfig(metrics, publisher, 500, false);
		InterceptorRegistry registry = new InterceptorRegistry();

		config.addInterceptors(registry);

		List<InterceptorRegistration> registrations = (List<InterceptorRegistration>) ReflectionTestUtils
			.getField(registry, "registrations");
		assertThat(registrations).hasSize(1);
		InterceptorRegistration registration = registrations.get(0);
		assertThat(ReflectionTestUtils.getField(registration, "interceptor"))
			.isSameAs(config.requestMonitorInterceptor());
		assertThat((List<String>) ReflectionTestUtils.getField(registration, "includePatterns"))
			.containsExactly("/**");
		assertThat((List<String>) ReflectionTestUtils.getField(registration, "excludePatterns"))
			.containsExactlyInAnyOrder("/actuator/**", "/error");
	}

	@Test
	@DisplayName("阈值与信任开关从配置注入，不写死在代码里")
	void acceptsConfiguredThreshold() {
		WebConfig config = new WebConfig(metrics, publisher, 120, true);

		RequestMonitorInterceptor interceptor = config.requestMonitorInterceptor();

		assertThat(ReflectionTestUtils.getField(interceptor, "slowThresholdMs")).isEqualTo(120L);
		assertThat(ReflectionTestUtils.getField(interceptor, "trustForwardedHeaders")).isEqualTo(true);
	}

}