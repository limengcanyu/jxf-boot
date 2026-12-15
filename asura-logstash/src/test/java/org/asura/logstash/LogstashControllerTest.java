package org.asura.logstash;

import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

	@Test
	@DisplayName("五个级别都能打：trace/debug/info/warn/error 一一映射到 slf4j，没有一个落空")
	void supportsAllFiveLevels() {
		for (String level : List.of("trace", "debug", "info", "warn", "error")) {
			LogstashController.LogRecord body =
					rest.getForObject("/printLog?level=" + level + "&count=1", LogstashController.LogRecord.class);

			assertThat(body).as("level=" + level).isNotNull();
			assertThat(body.level()).isEqualTo(level.toUpperCase(Locale.ROOT));
		}
	}

	@Test
	@DisplayName("级别大小写不敏感")
	void levelIsCaseInsensitive() {
		LogstashController.LogRecord body =
				rest.getForObject("/printLog?level=ErRoR", LogstashController.LogRecord.class);

		assertThat(body).isNotNull();
		assertThat(body.level()).isEqualTo("ERROR");
	}

	@Test
	@DisplayName("级别前后的空格会被 trim（HTTP 里不好带空格，直接打解析器）")
	void levelIsTrimmed() {
		assertThat(LogstashController.Level.parse(" ERROR ")).isEqualTo(LogstashController.Level.ERROR);
		assertThat(LogstashController.Level.parse("warn")).isEqualTo(LogstashController.Level.WARN);
	}

	@Test
	@DisplayName("不支持的值抛 400 并列出可用级别，而不是静默什么都不打")
	void unknownLevelNamesTheValidOnes() {
		assertThatThrownBy(() -> LogstashController.Level.parse("verbose"))
			.isInstanceOf(ResponseStatusException.class)
			.hasMessageContaining("不支持的日志级别：verbose")
			.hasMessageContaining("trace/debug/info/warn/error");
	}

	@Test
	@DisplayName("count=1 是合法下界，一条也照打")
	void acceptsLowerBound() {
		LogstashController.LogRecord body =
				rest.getForObject("/printLog?level=debug&count=1", LogstashController.LogRecord.class);

		assertThat(body.count()).isEqualTo(1);
	}

	@Test
	@DisplayName("每次请求的 traceId 都不一样，长度固定 16")
	void traceIdIsFreshPerRequest() {
		LogstashController.LogRecord first =
				rest.getForObject("/printLog", LogstashController.LogRecord.class);
		LogstashController.LogRecord second =
				rest.getForObject("/printLog", LogstashController.LogRecord.class);

		assertThat(first.traceId()).hasSize(16).isNotEqualTo(second.traceId());
	}

}