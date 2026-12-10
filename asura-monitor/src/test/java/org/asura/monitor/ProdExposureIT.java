package org.asura.monitor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 这个模块的重点不是"端点能打开"，而是"生产上哪些不能打开"。
 *
 * <p>原来 {@code management.endpoints.web.exposure.include: "*"} —— 实测一次暴露 20 个端点，
 * 其中 {@code beans} / {@code conditions} / {@code configprops} / {@code threaddump} / {@code mappings}
 * 全是内部结构；{@code health} 的 {@code show-details: always} 连磁盘绝对路径和容量都给出去了。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "spring.profiles.active=prod")
@AutoConfigureTestRestTemplate
class ProdExposureIT {

	@Autowired
	private TestRestTemplate rest;

	@Test
	@DisplayName("内部结构端点在生产 profile 下不可访问")
	void internalEndpointsAreNotExposed() {
		assertThat(rest.getForEntity("/actuator/env", String.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(rest.getForEntity("/actuator/configprops", String.class).getStatusCode())
			.isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(rest.getForEntity("/actuator/beans", String.class).getStatusCode())
			.isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(rest.getForEntity("/actuator/threaddump", String.class).getStatusCode())
			.isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(rest.getForEntity("/actuator/mappings", String.class).getStatusCode())
			.isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test
	@DisplayName("health / info / metrics / prometheus 仍然可用——监控系统要能抓")
	void monitoringEndpointsStayAvailable() {
		assertThat(rest.getForEntity("/actuator/health", String.class).getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(rest.getForEntity("/actuator/info", String.class).getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(rest.getForEntity("/actuator/metrics", String.class).getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(rest.getForEntity("/actuator/prometheus", String.class).getStatusCode()).isEqualTo(HttpStatus.OK);
	}

	@Test
	@DisplayName("health 不向未认证调用者暴露组件详情")
	void healthHidesDetailsWithoutAuth() {
		String body = rest.getForObject("/actuator/health", String.class);

		assertThat(body).contains("\"status\":\"UP\"");
		assertThat(body).as("组件详情里有磁盘绝对路径、容量、证书链，不该给匿名调用者")
			.doesNotContain("components", "diskSpace", "path");
	}

}
