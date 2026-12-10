package org.asura.logstash;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 只验证接口契约：返回什么、什么情况 400。
 *
 * <p>"日志真的发出去了"由 {@link LogstashAppenderIT} 负责，这里不重复测网络。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
class LogstashControllerTest {

	@Autowired
	private TestRestTemplate rest;

	@Test
	@DisplayName("默认打一条 INFO，并返回 traceId")
	void printsInfoByDefault() {
		ResponseEntity<LogstashController.LogRecord> response =
				rest.getForEntity("/printLog", LogstashController.LogRecord.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().level()).isEqualTo("INFO");
		assertThat(response.getBody().count()).isEqualTo(1);
		assertThat(response.getBody().traceId()).hasSize(16);
	}

	@Test
	@DisplayName("级别和条数都能指定")
	void honoursLevelAndCount() {
		LogstashController.LogRecord body =
				rest.getForObject("/printLog?level=warn&count=3", LogstashController.LogRecord.class);

		assertThat(body).isNotNull();
		assertThat(body.level()).isEqualTo("WARN");
		assertThat(body.count()).isEqualTo(3);
	}

	@Test
	@DisplayName("级别拼错返回 400，而不是静默什么都不打")
	void rejectsUnknownLevel() {
		ResponseEntity<String> response = rest.getForEntity("/printLog?level=verbose", String.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
	}

	@Test
	@DisplayName("count 越界返回 400")
	void rejectsOutOfRangeCount() {
		assertThat(rest.getForEntity("/printLog?count=0", String.class).getStatusCode())
			.isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.getForEntity("/printLog?count=1001", String.class).getStatusCode())
			.isEqualTo(HttpStatus.BAD_REQUEST);
	}

}