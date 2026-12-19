package org.asura.logstash;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import ch.qos.logback.core.status.Status;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 端到端测一次：真的开一个 TCP 端口当 Logstash，看 {@code logstash.xml} 能不能把日志发出来。
 *
 * <p>不依赖 Logstash 容器——{@link net.logstash.logback.appender.LogstashTcpSocketAppender}
 * 要的就是一个能收字节的 socket，用 {@link ServerSocket} 足够。
 *
 * <p>这条测试是为了盯住 {@code DOCKER_HOST} 那个 bug：地址拼错时 appender 会报
 * "No destination was configured" 然后整个废掉，应用照常启动、日志一条不通，
 * 只有启动时一行 ERROR 可查。
 */
class LogstashAppenderIT {

	/** 建连 + flush，本地回环给 15 秒足够。 */
	private static final Duration TIMEOUT = Duration.ofSeconds(15);

	private ServerSocket server;

	private LoggerContext context;

	private String originalHost;

	private String originalPort;

	@BeforeEach
	void setUp() throws IOException {
		server = new ServerSocket(0);
		originalHost = System.getProperty("LOGSTASH_HOST");
		originalPort = System.getProperty("LOGSTASH_PORT");
		System.setProperty("LOGSTASH_HOST", "localhost");
		System.setProperty("LOGSTASH_PORT", String.valueOf(server.getLocalPort()));
	}

	@AfterEach
	void tearDown() throws IOException {
		restore("LOGSTASH_HOST", originalHost);
		restore("LOGSTASH_PORT", originalPort);
		if (context != null) {
			context.stop();
		}
		server.close();
	}

	@Test
	@DisplayName("logstash.xml 会把日志以一行 JSON 发到配置的地址")
	void sendsJsonToConfiguredDestination() throws Exception {
		context = load("logback-test-tcp.xml");
		Logger logger = context.getLogger("org.asura.logstash.it");

		// 用这个 LoggerContext 自己的 MDCAdapter：新建的 context 不走全局 MDC 静态类
		context.getMDCAdapter().put("traceId", "it-trace-0001");
		logger.info("冒烟日志");
		context.getMDCAdapter().clear();

		String json = acceptOneLine();

		assertThat(json).startsWith("{").endsWith("}");
		assertThat(json).contains("\"message\":\"冒烟日志\"");
		assertThat(json).contains("\"level\":\"INFO\"");
		assertThat(json).contains("\"traceId\":\"it-trace-0001\"");
	}

	@Test
	@DisplayName("没配 LOGSTASH_PORT 时落到 5000，不会拼出非法地址")
	void fallsBackToDefaultPort() throws Exception {
		System.clearProperty("LOGSTASH_PORT");
		context = load("logback-test-tcp.xml");

		assertThat(context.getStatusManager().getCopyOfStatusList())
			.extracting(Status::getMessage)
			.noneMatch(message -> message != null && message.contains("Invalid destination"));

		assertThat(context.getLogger("root").getAppender("LOGSTASH"))
			.as("appender 必须真的挂上了，否则日志静默丢失")
			.isNotNull();
	}

	private LoggerContext load(String resource) throws Exception {
		LoggerContext ctx = new LoggerContext();
		ctx.setName("it-" + resource);
		ctx.setMDCAdapter(new LogbackMDCAdapter());

		JoranConfigurator configurator = new JoranConfigurator();
		configurator.setContext(ctx);
		configurator.doConfigure(getClass().getClassLoader().getResource(resource));

		assertThat(ctx.getStatusManager().getCopyOfStatusList())
			.as("logback 配置加载不应有 ERROR 级别的状态")
			.noneMatch(status -> status.getLevel() == Status.ERROR);
		return ctx;
	}

	private String acceptOneLine() throws IOException {
		server.setSoTimeout((int) TIMEOUT.toMillis());
		try (Socket socket = server.accept()) {
			socket.setSoTimeout((int) TIMEOUT.toMillis());
			BufferedReader reader = new BufferedReader(
					new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
			return reader.readLine();
		}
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