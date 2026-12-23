package org.asura.monitor;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatusCode;
import org.springframework.test.web.servlet.client.RestTestClient;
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
class ProdExposureIT {

	@LocalServerPort
	private int port;

	private RestTestClient client;

	@BeforeEach
	void setUp() {
		client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
	}

	/** 只取状态码：这一组用例验的是"暴露/不暴露"，不是 body 结构。 */
	private HttpStatusCode status(String uri) {
		return client.get().uri(uri).exchange()
				.expectBody(String.class).returnResult().getStatus();
	}

	private String body(String uri) {
		return client.get().uri(uri).exchange()
				.expectBody(String.class).returnResult().getResponseBody();
	}

	@Test
	@DisplayName("内部结构端点在生产 profile 下不可访问")
	void internalEndpointsAreNotExposed() {
		assertThat(status("/actuator/env")).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(status("/actuator/configprops"))
			.isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(status("/actuator/beans"))
			.isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(status("/actuator/threaddump"))
			.isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(status("/actuator/mappings"))
			.isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test
	@DisplayName("health / info / metrics / prometheus 仍然可用——监控系统要能抓")
	void monitoringEndpointsStayAvailable() {
		assertThat(status("/actuator/health")).isEqualTo(HttpStatus.OK);
		assertThat(status("/actuator/info")).isEqualTo(HttpStatus.OK);
		assertThat(status("/actuator/metrics")).isEqualTo(HttpStatus.OK);
		assertThat(status("/actuator/prometheus")).isEqualTo(HttpStatus.OK);
	}

	@Test
	@DisplayName("health 不向未认证调用者暴露组件详情")
	void healthHidesDetailsWithoutAuth() {
		String body = body("/actuator/health");

		assertThat(body).contains("\"status\":\"UP\"");
		assertThat(body).as("组件详情里有磁盘绝对路径、容量、证书链，不该给匿名调用者")
			.doesNotContain("components", "diskSpace", "path");
	}

}
