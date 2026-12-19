package org.asura.log.alert;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 慢请求用 WARN 而不是 ERROR：打成 ERROR 会污染错误率，触发一堆"接口错误率上升"的假告警。
 */
class SlowRequestHandlerTest {

	private final SlowRequestHandler handler = new SlowRequestHandler();

	private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

	@BeforeEach
	void attachAppender() {
		logs.start();
		((Logger) LoggerFactory.getLogger(SlowRequestHandler.class)).addAppender(logs);
	}

	@AfterEach
	void detachAppender() {
		((Logger) LoggerFactory.getLogger(SlowRequestHandler.class)).detachAppender(logs);
		logs.stop();
	}

	@Test
	@DisplayName("事件原样携带四个字段，监听方不需要再拼字符串")
	void eventCarriesFields() {
		SlowRequestEvent event = new SlowRequestEvent("GET:/api/test/delay", 612.5, "10.1.2.3", "{delayMs=600}");

		assertThat(event.requestKey()).isEqualTo("GET:/api/test/delay");
		assertThat(event.durationMs()).isEqualTo(612.5);
		assertThat(event.clientIp()).isEqualTo("10.1.2.3");
		assertThat(event.params()).isEqualTo("{delayMs=600}");
	}

	@Test
	@DisplayName("慢请求打 WARN，耗时保留两位小数")
	void logsWarnWithFormattedDuration() {
		handler.handleSlowRequest(new SlowRequestEvent("GET:/api/test/delay", 612.3, "10.1.2.3", "{delayMs=600}"));

		assertThat(logs.list).singleElement().satisfies(event -> {
			assertThat(event.getLevel()).isEqualTo(Level.WARN);
			assertThat(event.getFormattedMessage()).contains("[慢请求]", "GET:/api/test/delay", "612.30ms", "IP:10.1.2.3",
					"{delayMs=600}");
		});
	}

}