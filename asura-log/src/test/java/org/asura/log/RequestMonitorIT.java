package org.asura.log;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.core.instrument.Timer;
import org.asura.common.util.UlidGenerator;
import org.asura.log.alert.SlowRequestHandler;
import org.asura.log.interceptor.RequestMonitorInterceptor;
import org.asura.log.metrics.RequestMetrics;
import org.asura.log.trace.TraceIdFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 端到端验证三件靠"看日志觉得没问题"很容易漏掉的事：
 * 指标单位、慢请求告警级别、日志里的状态码跟真实响应是否一致。
 *
 * <p>每个用例走不同路径，避免共用 Spring 上下文时指标互相污染。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
class RequestMonitorIT {

	@Autowired
	private TestRestTemplate rest;

	@Autowired
	private RequestMetrics requestMetrics;

	@Autowired
	private io.micrometer.core.instrument.MeterRegistry meterRegistry;

	private final ListAppender<ILoggingEvent> interceptorLogs = new ListAppender<>();

	private final ListAppender<ILoggingEvent> alertLogs = new ListAppender<>();

	@BeforeEach
	void attachAppenders() {
		attach(RequestMonitorInterceptor.class, interceptorLogs);
		attach(SlowRequestHandler.class, alertLogs);
	}

	@AfterEach
	void detachAppenders() {
		detach(RequestMonitorInterceptor.class, interceptorLogs);
		detach(SlowRequestHandler.class, alertLogs);
	}

	@Test
	@DisplayName("普通请求耗时记为秒，不会放大 1000 倍")
	void recordsDurationInSeconds() {
		ResponseEntity<String> response = rest.getForEntity("/api/test/basic", String.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);

		Timer timer = meterRegistry.find("http.request.duration").tag("request", "GET:/api/test/basic").timer();
		assertThat(timer).isNotNull();
		assertThat(timer.count()).isPositive();
		assertThat(timer.totalTime(TimeUnit.SECONDS))
			.as("一次本地请求不可能耗时 1 秒以上；大于 1 说明又把毫秒当秒了")
			.isLessThan(1.0);
	}

	@Test
	@DisplayName("超过阈值的请求发慢请求事件，且用 WARN 不用 ERROR")
	void raisesSlowRequestAlert() {
		long startedAt = System.nanoTime();
		rest.getForEntity("/api/test/delay?delayMs=600", String.class);
		long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);

		assertThat(elapsedMs).isGreaterThanOrEqualTo(500);

		List<ILoggingEvent> alerts = alertLogs.list;
		assertThat(alerts).anySatisfy(event -> {
			assertThat(event.getLevel().toString()).as("慢不等于错，打成 ERROR 会污染错误率").isEqualTo("WARN");
			assertThat(event.getFormattedMessage()).contains("[慢请求]", "GET:/api/test/delay");
		});
	}

	@Test
	@DisplayName("异常请求的日志状态码与真实响应一致")
	void logsRealStatusOnException() {
		ResponseEntity<String> response = rest.getForEntity("/api/test/with-exception?throwException=true", String.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);

		assertThat(interceptorLogs.list).anySatisfy(event ->
				assertThat(event.getFormattedMessage()).contains("GET:/api/test/with-exception", "状态:500"));

		assertThat(meterRegistry.find("http.request.exception")
			.tag("request", "GET:/api/test/with-exception")
			.counter()).isNotNull();
	}

	@Test
	@DisplayName("请求结束后活跃请求数回到 0")
	void releasesActiveRequestCounter() {
		rest.postForEntity("/api/test/json-body", java.util.Map.of("a", 1), String.class);

		assertThat(requestMetrics.activeRequests()).isZero();
	}

	@Test
	@DisplayName("参数里的敏感值不进日志")
	void neverLogsRawPasswords() {
		rest.getForEntity("/api/test/with-params?name=test&age=20&mobile=13800138000&password=123456", String.class);

		assertThat(interceptorLogs.list)
			.extracting(ILoggingEvent::getFormattedMessage)
			.anySatisfy(message -> assertThat(message).contains("GET:/api/test/with-params", "password=***"))
			.allSatisfy(message -> assertThat(message).doesNotContain("123456", "13800138000"));
	}

	@Test
	@DisplayName("delayMs 越界返回 400，不会挂住线程")
	void rejectsOutOfRangeDelay() {
		assertThat(rest.getForEntity("/api/test/delay?delayMs=-1", String.class).getStatusCode())
			.isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.getForEntity("/api/test/delay?delayMs=600000", String.class).getStatusCode())
			.isEqualTo(HttpStatus.BAD_REQUEST);
	}

	@Test
	@DisplayName("表单数组与嵌套属性的 key 也脱敏：password[] / user.password 是真会出现的形态")
	void masksArrayAndNestedKeys() {
		rest.getForEntity("/api/test/with-params?name=test&password[]=654321&user.password=888888", String.class);

		assertThat(interceptorLogs.list)
			.extracting(ILoggingEvent::getFormattedMessage)
			.anySatisfy(message -> assertThat(message).contains("GET:/api/test/with-params"))
			.allSatisfy(message -> assertThat(message).doesNotContain("654321", "888888"));
	}

	@Test
	@DisplayName("超长的 X-Trace-Id 不采用：响应头换成自己生成的 ULID，不把 200 字符的串写回去")
	void unsafeTraceIdHeaderIsReplaced() {
		HttpHeaders headers = new HttpHeaders();
		headers.add(TraceIdFilter.TRACE_ID_HEADER, "a".repeat(200));

		ResponseEntity<String> response = rest.exchange("/api/test/basic", HttpMethod.GET,
				new HttpEntity<>(headers), String.class);

		String traceId = response.getHeaders().getFirst(TraceIdFilter.TRACE_ID_HEADER);
		assertThat(traceId).isNotNull();
		assertThat(UlidGenerator.isValid(traceId)).isTrue();
	}

	@Test
	@DisplayName("合法的上游 traceId 原样沿用，跨服务串联不被打断")
	void safeTraceIdHeaderIsReused() {
		HttpHeaders headers = new HttpHeaders();
		headers.add(TraceIdFilter.TRACE_ID_HEADER, "gateway-abc_1.2");

		ResponseEntity<String> response = rest.exchange("/api/test/basic", HttpMethod.GET,
				new HttpEntity<>(headers), String.class);

		assertThat(response.getHeaders().getFirst(TraceIdFilter.TRACE_ID_HEADER)).isEqualTo("gateway-abc_1.2");
	}

	private static void attach(Class<?> type, ListAppender<ILoggingEvent> appender) {
		appender.start();
		((Logger) LoggerFactory.getLogger(type)).addAppender(appender);
	}

	private static void detach(Class<?> type, ListAppender<ILoggingEvent> appender) {
		((Logger) LoggerFactory.getLogger(type)).detachAppender(appender);
		appender.stop();
	}

}
