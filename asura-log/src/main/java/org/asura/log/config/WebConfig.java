package org.asura.log.config;

import org.asura.log.interceptor.RequestMonitorInterceptor;
import org.asura.log.metrics.RequestMetrics;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 注册请求监控拦截器。
 *
 * <p>配置项都走 {@code request.monitor.*}，构造器注入，不混用字段 {@code @Value}。
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

	private final RequestMonitorInterceptor interceptor;

	public WebConfig(RequestMetrics requestMetrics, ApplicationEventPublisher eventPublisher,
			@Value("${request.monitor.slow-threshold-ms:500}") long slowThresholdMs,
			@Value("${request.monitor.trust-forwarded-headers:false}") boolean trustForwardedHeaders) {
		this.interceptor = new RequestMonitorInterceptor(slowThresholdMs, trustForwardedHeaders,
				requestMetrics, eventPublisher);
	}

	@Bean
	public RequestMonitorInterceptor requestMonitorInterceptor() {
		return interceptor;
	}

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		registry.addInterceptor(interceptor)
			.addPathPatterns("/**")
			// 排除监控端点自身，否则 /actuator 的调用也会被统计、互相干扰
			.excludePathPatterns("/actuator/**", "/error");
	}

}
