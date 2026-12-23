package org.asura.monitor;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatusCode;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;

/**
 * 不指定任何 profile 时的行为。
 *
 * <p>原来是 {@code spring.profiles.active: ${PROFILE:dev}}——漏配环境变量的机器直接落进
 * "所有端点全开、值不脱敏"的那套配置，正是这个模块自己警告过的复制粘贴事故。默认必须是收紧的那套。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DefaultProfileIT {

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

	@Autowired
	private Environment environment;

	@Test
	@DisplayName("未指定 profile 时生效的是 prod，而不是全开的 dev")
	void defaultsToProd() {
		assertThat(environment.getActiveProfiles()).as("没有显式指定，active 应该为空").isEmpty();
		assertThat(environment.getDefaultProfiles()).containsExactly("prod");
		assertThat(environment.matchesProfiles("prod")).isTrue();
		assertThat(environment.matchesProfiles("dev")).isFalse();
	}

	@Test
	@DisplayName("未指定 profile 时内部结构端点不可访问")
	void internalEndpointsHiddenByDefault() {
		assertThat(status("/actuator/env")).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(status("/actuator/beans")).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(status("/actuator/threaddump"))
			.isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test
	@DisplayName("未指定 profile 时监控端点照常可用，health 只给状态")
	void monitoringEndpointsStayAvailableByDefault() {
		assertThat(status("/actuator/health")).isEqualTo(HttpStatus.OK);
		assertThat(status("/actuator/prometheus")).isEqualTo(HttpStatus.OK);

		String health = body("/actuator/health");
		assertThat(health).contains("\"status\":\"UP\"");
		assertThat(health).doesNotContain("components", "diskSpace");
	}

}
