package org.asura.monitor;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;

/**
 * 不指定任何 profile 时的行为。
 *
 * <p>原来是 {@code spring.profiles.active: ${PROFILE:dev}}——漏配环境变量的机器直接落进
 * "所有端点全开、值不脱敏"的那套配置，正是这个模块自己警告过的复制粘贴事故。默认必须是收紧的那套。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
class DefaultProfileIT {

	@Autowired
	private TestRestTemplate rest;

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
		assertThat(rest.getForEntity("/actuator/env", String.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(rest.getForEntity("/actuator/beans", String.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(rest.getForEntity("/actuator/threaddump", String.class).getStatusCode())
			.isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test
	@DisplayName("未指定 profile 时监控端点照常可用，health 只给状态")
	void monitoringEndpointsStayAvailableByDefault() {
		assertThat(rest.getForEntity("/actuator/health", String.class).getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(rest.getForEntity("/actuator/prometheus", String.class).getStatusCode()).isEqualTo(HttpStatus.OK);

		String health = rest.getForObject("/actuator/health", String.class);
		assertThat(health).contains("\"status\":\"UP\"");
		assertThat(health).doesNotContain("components", "diskSpace");
	}

}
