package org.asura.logstash;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import net.logstash.logback.encoder.LogstashEncoder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 只测编码格式，不碰网络：Logstash 那边认的就是这几行 JSON 里的字段名。
 */
class LogstashEncoderTest {

	private final LoggerContext context = createContext();

	/** 新建的 LoggerContext 默认没有 MDCAdapter，encoder 读 MDC 时会 NPE。 */
	private static LoggerContext createContext() {
		LoggerContext ctx = new LoggerContext();
		ctx.setMDCAdapter(new LogbackMDCAdapter());
		return ctx;
	}

	private final LogstashEncoder encoder = new LogstashEncoder();

	@AfterEach
	void tearDown() {
		encoder.stop();
		context.stop();
	}

	@Test
	@DisplayName("输出的是一行合法 JSON，字段是 Logstash 认识的名字")
	void encodesSingleLineJson() {
		String json = encode(Level.INFO, "hello logstash");

		// 末尾那一个换行是"一事件一行"的分隔符，正常；正文里不能再有换行。
		assertThat(json.strip()).doesNotContain("\n", "正文出现换行会让 Logstash 的 codec 切错事件");
		assertThat(json).contains("\"@timestamp\"", "\"@version\"");
		assertThat(json).contains("\"message\":\"hello logstash\"");
		assertThat(json).contains("\"level\":\"INFO\"");
		assertThat(json).contains("\"level_value\":20000");
		assertThat(json).contains("\"logger_name\":\"org.asura.logstash.test\"");
		assertThat(json).contains("\"thread_name\"");
	}

	@Test
	@DisplayName("MDC 里的 traceId 作为独立字段输出，不是塞在 message 里")
	void putsMdcFieldAtTopLevel() {
		Logger logger = context.getLogger("org.asura.logstash.test");
		LoggingEvent event = new LoggingEvent("org.asura.logstash.test", logger, Level.WARN, "带链路 id", null, null);
		// 不经过全局 MDC 静态类：新建的 LoggerContext 没有 MDCAdapter，MDC.put 会 NPE。
		event.setMDCPropertyMap(Map.of("traceId", "a1b2c3d4e5f60718"));

		String json = new String(startEncoder().encode(event), StandardCharsets.UTF_8);

		assertThat(json).contains("\"traceId\":\"a1b2c3d4e5f60718\"");
		assertThat(json).contains("\"level\":\"WARN\"");
	}

	@Test
	@DisplayName("异常栈以 stack_trace 字段给出，不是拼进 message")
	void putsStackTraceInDedicatedField() {
		Logger logger = context.getLogger("org.asura.logstash.test");
		LoggingEvent event = new LoggingEvent("org.asura.logstash.test", logger, Level.ERROR, "炸了",
				new IllegalStateException("boom"), null);

		String json = new String(startEncoder().encode(event), StandardCharsets.UTF_8);

		assertThat(json).contains("\"stack_trace\"");
		assertThat(json).contains("IllegalStateException: boom");
		assertThat(json).contains("\"message\":\"炸了\"");
	}

	private String encode(Level level, String message) {
		Logger logger = context.getLogger("org.asura.logstash.test");
		LoggingEvent event = new LoggingEvent("org.asura.logstash.test", logger, level, message, null, null);
		return new String(startEncoder().encode(event), StandardCharsets.UTF_8);
	}

	private LogstashEncoder startEncoder() {
		encoder.setContext(context);
		encoder.start();
		return encoder;
	}

}