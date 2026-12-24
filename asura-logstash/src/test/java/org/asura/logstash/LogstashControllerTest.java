package org.asura.logstash;

import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 只验证接口契约：返回什么、什么情况 400。
 *
 * <p>"日志真的发出去了"由 {@link LogstashAppenderIT} 负责，这里不重复测网络。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LogstashControllerTest {

	@LocalServerPort
	private int port;

	private RestTestClient client;

	@BeforeEach
	void setUp() {
		client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
	}

	private <T> EntityExchangeResult<T> get(String path, Class<T> type) {
		return client.get().uri(path).exchange().expectBody(type).returnResult();
	}

	private <T> T body(String path, Class<T> type) {
		return get(path, type).getResponseBody();
	}

	@Test
	@DisplayName("默认打一条 INFO，并返回 traceId")
	void printsInfoByDefault() {
		EntityExchangeResult<LogstashController.LogRecord> response =
				get("/printLog", LogstashController.LogRecord.class);

		assertThat(response.getStatus()).isEqualTo(HttpStatus.OK);
		assertThat(response.getResponseBody()).isNotNull();
		assertThat(response.getResponseBody().level()).isEqualTo("INFO");
		assertThat(response.getResponseBody().count()).isEqualTo(1);
		assertThat(response.getResponseBody().written()).isEqualTo(1);
		assertThat(response.getResponseBody().traceId()).hasSize(16);
	}

	@Test
	@DisplayName("级别和条数都能指定")
	void honoursLevelAndCount() {
		LogstashController.LogRecord body =
				body("/printLog?level=warn&count=3", LogstashController.LogRecord.class);

		assertThat(body).isNotNull();
		assertThat(body.level()).isEqualTo("WARN");
		assertThat(body.count()).isEqualTo(3);
	}

	@Test
	@DisplayName("级别拼错返回 400，而不是静默什么都不打")
	void rejectsUnknownLevel() {
		EntityExchangeResult<String> response = get("/printLog?level=verbose", String.class);

		assertThat(response.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
		// 整改前这里只有一个英文 "Bad Request"，中文原因躺在 message 里没人看得见
		assertThat(response.getResponseBody()).contains("不支持的日志级别：verbose");
		assertThat(response.getResponseBody()).contains("trace/debug/info/warn/error");
	}

	@Test
	@DisplayName("运行时级别过滤掉的条数如实报告：level=trace 时 written=0，而不是假装打了 count 条")
	void reportsWrittenZeroWhenFiltered() {
		LogstashController.LogRecord body =
				body("/printLog?level=trace&count=5", LogstashController.LogRecord.class);

		assertThat(body).isNotNull();
		assertThat(body.count()).as("请求条数").isEqualTo(5);
		assertThat(body.written()).as("测试上下文 root 是 INFO，TRACE 一条都出不去").isZero();
	}

	@Test
	@DisplayName("没被过滤的级别 written 等于 count")
	void reportsWrittenEqualToCountWhenNotFiltered() {
		LogstashController.LogRecord body =
				body("/printLog?level=warn&count=3", LogstashController.LogRecord.class);

		assertThat(body).isNotNull();
		assertThat(body.written()).isEqualTo(3);
	}

	@Test
	@DisplayName("不存在的路径回中文信封，而不是 Spring 的 error=Not Found")
	void unknownPathHasChineseEnvelope() {
		EntityExchangeResult<String> response = get("/nope", String.class);

		assertThat(response.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(response.getResponseBody()).contains("接口不存在").contains("/nope");
		// title 要单独断言：detail 里也带"接口不存在"，只看 contains 的话 title 被换成空串照样过
		assertThat(response.getResponseBody()).contains("\"title\":\"接口不存在\"");
		assertThat(response.getResponseBody()).doesNotContain("\"error\"");
	}

	@Test
	@DisplayName("POST 打到只接受 GET 的接口回 405 中文信封")
	void wrongMethodHasChineseEnvelope() {
		EntityExchangeResult<String> response = client.post().uri("/printLog").exchange()
				.expectBody(String.class).returnResult();

		assertThat(response.getStatus()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
		assertThat(response.getResponseBody()).contains("请求方法不支持").contains("GET");
	}

	@Test
	@DisplayName("count 越界返回 400，并说明合法区间")
	void rejectsOutOfRangeCount() {
		EntityExchangeResult<String> zero = get("/printLog?count=0", String.class);
		assertThat(zero.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(zero.getResponseBody()).contains("count 必须在 1 ~ 1000 之间").contains("收到 0");

		EntityExchangeResult<String> tooBig = get("/printLog?count=1001", String.class);
		assertThat(tooBig.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(tooBig.getResponseBody()).contains("收到 1001");
	}

	@Test
	@DisplayName("count 的两个合法边界 1 与 1000 都能通过，不是只有越界才被测过")
	void acceptsBothCountBoundaries() {
		// 用 trace：root 是 INFO，trace 被过滤掉，所以不会真打 1000 行日志
		LogstashController.LogRecord one = new LogstashController().printLog("trace", 1);
		assertThat(one.count()).isEqualTo(1);

		LogstashController.LogRecord max = new LogstashController().printLog("trace", 1000);
		assertThat(max.count()).isEqualTo(1000);
		assertThat(max.written()).isZero();
	}

	@Test
	@DisplayName("日志真的写到了 logger：不能只把 written 加一，容器里什么都没有")
	void printLogReallyWritesToLogger() {
		ch.qos.logback.classic.Logger logger =
				(ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(LogstashController.class);
		ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender =
				new ch.qos.logback.core.read.ListAppender<>();
		appender.start();
		logger.addAppender(appender);
		try {
			LogstashController.LogRecord record = new LogstashController().printLog("info", 3);

			assertThat(record.written()).isEqualTo(3);
			assertThat(appender.list)
					.as("删掉 level.log / action.log 之后这里一条都收不到")
					.hasSize(3);
			assertThat(appender.list.get(0).getFormattedMessage()).isEqualTo("第 1 / 3 条日志");
			assertThat(appender.list.get(0).getMDCPropertyMap()).containsEntry("traceId", record.traceId());
		}
		finally {
			logger.detachAppender(appender);
		}
	}

	@Test
	@DisplayName("count 不是数字时回 400 中文信封，而不是框架的 Failed to convert value of type")
	void rejectsNonNumericCount() {
		EntityExchangeResult<String> response = get("/printLog?count=abc", String.class);

		assertThat(response.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(response.getResponseBody()).contains("请求不合法");
		// 响应体是 JSON，引号被转义成 \" —— 分段断言，不拼整串
		assertThat(response.getResponseBody()).contains("参数 count 的值").contains("abc").contains("需要 int");
		assertThat(response.getResponseBody()).doesNotContain("Failed to convert", "MethodArgumentTypeMismatchException");
	}

	@Test
	@DisplayName("五个级别都能打：trace/debug/info/warn/error 一一映射到 slf4j，没有一个落空")
	void supportsAllFiveLevels() {
		for (String level : List.of("trace", "debug", "info", "warn", "error")) {
			LogstashController.LogRecord body =
					body("/printLog?level=" + level + "&count=1", LogstashController.LogRecord.class);

			assertThat(body).as("level=" + level).isNotNull();
			assertThat(body.level()).isEqualTo(level.toUpperCase(Locale.ROOT));
		}
	}

	@Test
	@DisplayName("级别大小写不敏感")
	void levelIsCaseInsensitive() {
		LogstashController.LogRecord body =
				body("/printLog?level=ErRoR", LogstashController.LogRecord.class);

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
				body("/printLog?level=debug&count=1", LogstashController.LogRecord.class);

		assertThat(body.count()).isEqualTo(1);
	}

	@Test
	@DisplayName("每次请求的 traceId 都不一样，长度固定 16")
	void traceIdIsFreshPerRequest() {
		LogstashController.LogRecord first =
				body("/printLog", LogstashController.LogRecord.class);
		LogstashController.LogRecord second =
				body("/printLog", LogstashController.LogRecord.class);

		assertThat(first.traceId()).hasSize(16).isNotEqualTo(second.traceId());
	}

}