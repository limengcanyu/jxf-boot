package org.asura.logstash;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.ServerSocket;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

/**
 * prd profile + Logstash 端口不通时，聚合健康与探针组的分工。
 *
 * <p>聚合 {@code /actuator/health} 会 503（这是对的：日志管道确实断了，要能被监控看见）；
 * 但把它当探针就变成了事故放大器——编排系统看到不健康就重启实例，重启期间日志继续丢，
 * 重启完还是连不上，于是循环。所以 {@code liveness} / {@code readiness} 里不能有 logstash。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "spring.profiles.active=prd")
class LogstashHealthGroupsIT {

	/** 先占一个端口再放掉，保证这个端口上一定没人监听。 */
	private static final int DEAD_PORT = deadPort();

	private static final String ORIGINAL_HOST = System.getProperty("LOGSTASH_HOST");

	private static final String ORIGINAL_PORT = System.getProperty("LOGSTASH_PORT");

	static {
		System.setProperty("LOGSTASH_HOST", "127.0.0.1");
		System.setProperty("LOGSTASH_PORT", String.valueOf(DEAD_PORT));
	}

	@LocalServerPort
	private int port;

	private RestTestClient client;

	@BeforeEach
	void setUp() {
		client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
	}

	private EntityExchangeResult<String> health(String path) {
		return client.get().uri(path).exchange().expectBody(String.class).returnResult();
	}

	@Test
	@DisplayName("Logstash 断开时聚合健康是 503，detail 说清日志正在丢弃")
	void aggregateTurnsDownWhenLogstashUnreachable() {
		EntityExchangeResult<String> response = health("/actuator/health");

		assertThat(response.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
		assertThat(response.getResponseBody()).contains("\"logstash\"").contains("日志正在丢弃");
		assertThat(response.getResponseBody()).contains("\"status\":\"DOWN\"");
	}

	@Test
	@DisplayName("同一次故障里 liveness 仍是 200 UP，且不含 logstash 组件")
	void livenessIgnoresLogstash() {
		EntityExchangeResult<String> response = health("/actuator/health/liveness");

		assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
		assertThat(response.getResponseBody()).contains("\"status\":\"UP\"");
		assertThat(response.getResponseBody()).as("logstash 进探针组就等于把日志故障升级成重启风暴")
			.doesNotContain("logstash");
	}

	@Test
	@DisplayName("readiness 同样不跟着 Logstash 掉")
	void readinessIgnoresLogstash() {
		EntityExchangeResult<String> response = health("/actuator/health/readiness");

		assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
		assertThat(response.getResponseBody()).contains("\"status\":\"UP\"");
		assertThat(response.getResponseBody()).doesNotContain("logstash");
	}

	private static int deadPort() {
		try (ServerSocket socket = new ServerSocket(0)) {
			return socket.getLocalPort();
		}
		catch (IOException e) {
			throw new IllegalStateException("占不到临时端口，用例无法继续", e);
		}
	}

	@AfterAll
	static void restore() {
		restore("LOGSTASH_HOST", ORIGINAL_HOST);
		restore("LOGSTASH_PORT", ORIGINAL_PORT);
	}

	private static void restore(String key, String value) {
		if (value == null) {
			System.clearProperty(key);
		}
		else {
			System.setProperty(key, value);
		}
	}

}
