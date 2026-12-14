package org.asura.log.interceptor;

import java.util.concurrent.TimeUnit;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.asura.log.alert.SlowRequestEvent;
import org.asura.log.metrics.RequestMetrics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 拦截器里三处"日志看着正常、线上是错的"的地方：
 * <ul>
 * <li>异步二次 dispatch 会再进一次 {@code preHandle}，重复计数活跃请求；</li>
 * <li>异常请求 {@code response.getStatus()} 仍是 200，日志会写"状态:200"而用户拿到 500；</li>
 * <li>任意分支抛异常都不能漏掉 {@code decrementActiveRequests}，否则 gauge 只涨不跌。</li>
 * </ul>
 */
class RequestMonitorInterceptorTest {

	private final RequestMetrics metrics = mock(RequestMetrics.class);

	private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);

	private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

	@BeforeEach
	void attachAppender() {
		logs.start();
		((Logger) LoggerFactory.getLogger(RequestMonitorInterceptor.class)).addAppender(logs);
	}

	@AfterEach
	void detachAppender() {
		((Logger) LoggerFactory.getLogger(RequestMonitorInterceptor.class)).detachAppender(logs);
		logs.stop();
	}

	private RequestMonitorInterceptor interceptor() {
		return new RequestMonitorInterceptor(500, false, metrics, publisher);
	}

	@Test
	@DisplayName("异步请求二次进 preHandle 只计一次活跃数，开始时间落在 request attribute 上")
	void countsActiveRequestOnlyOnce() {
		RequestMonitorInterceptor interceptor = interceptor();
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/test/basic");
		MockHttpServletResponse response = new MockHttpServletResponse();

		assertThat(interceptor.preHandle(request, response, new Object())).isTrue();
		assertThat(interceptor.preHandle(request, response, new Object())).isTrue();

		verify(metrics, times(1)).incrementActiveRequests();
		assertThat(request.getAttributeNames().hasMoreElements()).isTrue();
	}

	@Test
	@DisplayName("没有开始时间的子请求（forward/include）不参与统计")
	void skipsWhenStartTimeMissing() {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/test/basic");

		interceptor().afterCompletion(request, new MockHttpServletResponse(), new Object(), null);

		verifyNoInteractions(metrics, publisher);
		assertThat(logs.list).isEmpty();
	}

	@Test
	@DisplayName("正常请求记 200、耗时取纳秒、不发慢请求事件，并清掉开始时间")
	void recordsSuccessfulRequest() {
		RequestMonitorInterceptor interceptor = interceptor();
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/test/basic");
		request.setRemoteAddr("10.1.2.3");
		request.addParameter("name", "test");
		MockHttpServletResponse response = new MockHttpServletResponse();

		interceptor.preHandle(request, response, new Object());
		interceptor.afterCompletion(request, response, new Object(), null);

		ArgumentCaptor<Long> nanos = ArgumentCaptor.forClass(Long.class);
		verify(metrics).recordRequest(eq("GET:/api/test/basic"), nanos.capture(), eq(false));
		assertThat(nanos.getValue()).isGreaterThanOrEqualTo(0L).isLessThan(TimeUnit.SECONDS.toNanos(5));

		verify(metrics).decrementActiveRequests();
		verifyNoInteractions(publisher);
		assertThat(logs.list).singleElement().satisfies(event -> {
			assertThat(event.getLevel()).isEqualTo(Level.INFO);
			assertThat(event.getFormattedMessage()).contains("GET:/api/test/basic", "状态:200", "IP:10.1.2.3",
					"参数:{name=test}");
		});
		assertThat(request.getAttributeNames().hasMoreElements())
			.as("开始时间用完即删，否则 forward 的第二次 afterCompletion 会再统计一遍")
			.isFalse();
	}

	@Test
	@DisplayName("抛异常但响应码还是 200 时，按 500 记录并计入异常数")
	void treatsExceptionAsServerError() {
		RequestMonitorInterceptor interceptor = interceptor();
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/test/with-exception");
		MockHttpServletResponse response = new MockHttpServletResponse();

		interceptor.preHandle(request, response, new Object());
		interceptor.afterCompletion(request, response, new Object(), new IllegalStateException("boom"));

		verify(metrics).recordRequest(eq("GET:/api/test/with-exception"), anyLong(), eq(true));
		assertThat(logs.list).singleElement().satisfies(event -> {
			assertThat(event.getLevel()).as("异常日志用 WARN").isEqualTo(Level.WARN);
			assertThat(event.getFormattedMessage()).contains("状态:500", "异常:java.lang.IllegalStateException: boom");
		});
	}

	@Test
	@DisplayName("异常时响应已显式给出 4xx，就保留原状态码，不算 5xx 失败")
	void keepsExplicitClientErrorStatus() {
		RequestMonitorInterceptor interceptor = interceptor();
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/test/delay");
		MockHttpServletResponse response = new MockHttpServletResponse();
		response.setStatus(400);

		interceptor.preHandle(request, response, new Object());
		interceptor.afterCompletion(request, response, new Object(), new IllegalArgumentException("bad delay"));

		verify(metrics).recordRequest(eq("GET:/api/test/delay"), anyLong(), eq(false));
		assertThat(logs.list).singleElement()
			.satisfies(event -> assertThat(event.getFormattedMessage()).contains("状态:400"));
	}

	@Test
	@DisplayName("超过阈值的请求发慢请求事件，携带已脱敏参数")
	void publishesSlowRequestEvent() {
		RequestMonitorInterceptor interceptor = new RequestMonitorInterceptor(0, false, metrics, publisher);
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/test/with-params");
		request.setRemoteAddr("10.1.2.3");
		request.addParameter("password", "123456");
		request.addParameter("name", "test");
		MockHttpServletResponse response = new MockHttpServletResponse();

		interceptor.preHandle(request, response, new Object());
		interceptor.afterCompletion(request, response, new Object(), null);

		ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
		verify(publisher).publishEvent(event.capture());
		assertThat(event.getValue()).isInstanceOf(SlowRequestEvent.class);
		SlowRequestEvent slow = (SlowRequestEvent) event.getValue();
		assertThat(slow.requestKey()).isEqualTo("GET:/api/test/with-params");
		assertThat(slow.durationMs()).isNotNegative();
		assertThat(slow.clientIp()).isEqualTo("10.1.2.3");
		assertThat(slow.params()).contains("password=***", "name=test").doesNotContain("123456");
	}

	@Test
	@DisplayName("阈值没超就不发事件（慢请求告警不能天天喊狼来了）")
	void doesNotPublishWhenUnderThreshold() {
		RequestMonitorInterceptor interceptor = new RequestMonitorInterceptor(Long.MAX_VALUE, false, metrics,
				publisher);
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/test/basic");
		MockHttpServletResponse response = new MockHttpServletResponse();

		interceptor.preHandle(request, response, new Object());
		interceptor.afterCompletion(request, response, new Object(), null);

		verify(publisher, never()).publishEvent(org.mockito.ArgumentMatchers.any(Object.class));
	}

	@Test
	@DisplayName("指标记录抛异常也一定减掉活跃数")
	void alwaysReleasesActiveRequestCounter() {
		RequestMonitorInterceptor interceptor = interceptor();
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/test/basic");
		MockHttpServletResponse response = new MockHttpServletResponse();
		doThrow(new IllegalStateException("meter registry down")).when(metrics)
			.recordRequest(anyString(), anyLong(), anyBoolean());

		interceptor.preHandle(request, response, new Object());

		assertThatThrownBy(() -> interceptor.afterCompletion(request, response, new Object(), null))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("meter registry down");
		verify(metrics).decrementActiveRequests();
	}

	@Test
	@DisplayName("不信任 X-Forwarded-For 时日志写 remoteAddr，且不写明文密码")
	void logsRemoteAddrAndMaskedParams() {
		RequestMonitorInterceptor interceptor = interceptor();
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/test/with-params");
		request.setRemoteAddr("10.1.2.3");
		request.addHeader("X-Forwarded-For", "9.9.9.9");
		request.addParameter("password", "123456");
		MockHttpServletResponse response = new MockHttpServletResponse();

		interceptor.preHandle(request, response, new Object());
		interceptor.afterCompletion(request, response, new Object(), null);

		assertThat(logs.list).singleElement().satisfies(event -> assertThat(event.getFormattedMessage())
			.contains("IP:10.1.2.3", "参数:{password=***}")
			.doesNotContain("9.9.9.9", "123456"));
	}

	@Test
	@DisplayName("显式信任 X-Forwarded-For 时用代理带来的真实客户端 IP")
	void usesForwardedIpWhenTrusted() {
		RequestMonitorInterceptor interceptor = new RequestMonitorInterceptor(500, true, metrics, publisher);
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/test/basic");
		request.setRemoteAddr("10.1.2.3");
		request.addHeader("X-Forwarded-For", "203.0.113.7, 10.0.0.1");
		MockHttpServletResponse response = new MockHttpServletResponse();

		interceptor.preHandle(request, response, new Object());
		interceptor.afterCompletion(request, response, new Object(), null);

		assertThat(logs.list).singleElement()
			.satisfies(event -> assertThat(event.getFormattedMessage()).contains("IP:203.0.113.7"));
	}

}