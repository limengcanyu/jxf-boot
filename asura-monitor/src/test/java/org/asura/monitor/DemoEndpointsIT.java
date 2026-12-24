package org.asura.monitor;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatusCode;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * dev profile 下的行为：端点全开、自定义健康检查与 info 生效、指标真的在涨。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "spring.profiles.active=dev")
class DemoEndpointsIT {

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
	private MeterRegistry meterRegistry;

	@Test
	@DisplayName("自定义健康检查出现在 health 的 demo 组件下")
	void customHealthIndicatorIsRegistered() {
		String body = body("/actuator/health");

		assertThat(body).contains("\"demo\"", "asura-monitor");
	}

	@Test
	@DisplayName("自定义 InfoContributor 让 /actuator/info 不再是空的")
	void infoContributorFillsInfoEndpoint() {
		String body = body("/actuator/info");

		assertThat(body).contains("asura-monitor");
	}

	@Test
	@DisplayName("业务接口调用会累加指标")
	void businessCallIncrementsCounter() {
		Counter before = meterRegistry.find("asura.monitor.query").tag("type", "company").counter();
		double beforeCount = before == null ? 0 : before.count();

		assertThat(status("/api/company/1")).isEqualTo(HttpStatus.OK);

		Counter after = meterRegistry.find("asura.monitor.query").tag("type", "company").counter();
		assertThat(after).isNotNull();
		assertThat(after.count()).isEqualTo(beforeCount + 1);
	}

	@Test
	@DisplayName("用户接口不返回密码")
	void userEndpointHasNoPassword() {
		String body = body("/api/user/1");

		assertThat(body).contains("\"username\":\"rock\"");
		assertThat(body).as("示例接口不该有 password 字段").doesNotContain("password");
	}

	@Test
	@DisplayName("Prometheus 抓取文本里按 type 分桶，且带 _bucket 能算分位数")
	void prometheusExposesTaggedHistogram() {
		status("/api/company/1");
		status("/api/user/1");

		String scrape = body("/actuator/prometheus");

		assertThat(scrape).contains("asura_monitor_query_total{type=\"company\"}");
		assertThat(scrape).contains("asura_monitor_query_total{type=\"user\"}");
		assertThat(scrape).contains("asura_monitor_query_duration_seconds_bucket{type=\"company\"");
		assertThat(scrape).contains("asura_monitor_query_duration_seconds_bucket{type=\"user\"");
	}

	@Test
	@DisplayName("/actuator/info 里的 activeProfiles 是运行时真值，不是写死的说明文字")
	void infoReportsActiveProfiles() {
		String body = body("/actuator/info");

		assertThat(body).contains("\"activeProfiles\":");
		assertThat(body).contains("\"dev\"");
	}

	@Test
	@DisplayName("prod profile 里关掉的端点，dev 里是开的——这正是两套配置的意义")
	void devExposesInternalEndpoints() {
		assertThat(status("/actuator/env")).isEqualTo(HttpStatus.OK);
		assertThat(status("/actuator/beans")).isEqualTo(HttpStatus.OK);
	}

}
