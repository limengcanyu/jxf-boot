package org.asura.logstash;

import static org.assertj.core.api.Assertions.assertThat;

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

/**
 * 两个 profile 的日志配置差异：dev 只打控制台，prd 才往 Logstash 发。
 *
 * <p>这条分工是模块的核心设计——"要不要发 Logstash"由 profile 决定，而不是靠把地址填错来关掉。
 * 地址填错时 appender 会整个废掉，应用照常启动、日志静默丢失，只有一行 ERROR 可查；
 * 用 profile 控制则是显式行为，配置里能一眼看出来。
 *
 * <p>这里直接 {@link JoranConfigurator} 加载两份配置，检查 root 上挂了哪些 appender。
 */
class LogstashProfileIT {

	private static final Duration TIMEOUT = Duration.ofSeconds(15);

	private String originalPort;

	@BeforeEach
	void rememberPort() {
		originalPort = System.getProperty("LOGSTASH_PORT");
	}

	@AfterEach
	void restorePort() {
		if (originalPort == null) {
			System.clearProperty("LOGSTASH_PORT");
		}
		else {
			System.setProperty("LOGSTASH_PORT", originalPort);
		}
	}

	@Test
	@DisplayName("dev 只挂 CONSOLE，不挂 LOGSTASH：本地开发不该因为连不上 Logstash 而丢日志")
	void devProfileOnlyUsesConsole() throws Exception {
		LoggerContext context = load("logback-spring-dev.xml");
		try {
			assertThat(context.getLogger("root").getAppender("CONSOLE")).isNotNull();
			assertThat(context.getLogger("root").getAppender("LOGSTASH")).isNull();
		}
		finally {
			context.stop();
		}
	}

	@Test
	@DisplayName("prd 同时挂 CONSOLE 与 LOGSTASH")
	void prdProfileAttachesBothAppenders() throws Exception {
		LoggerContext context = load("logback-spring-prd.xml");
		try {
			assertThat(context.getLogger("root").getAppender("CONSOLE")).isNotNull();
			assertThat(context.getLogger("root").getAppender("LOGSTASH")).isNotNull();
		}
		finally {
			context.stop();
		}
	}

	@Test
	@DisplayName("prd 下日志真的发到了 LOGSTASH_PORT 指向的端口")
	void prdProfileSendsJson() throws Exception {
		try (ServerSocket server = new ServerSocket(0)) {
			System.setProperty("LOGSTASH_HOST", "localhost");
			System.setProperty("LOGSTASH_PORT", String.valueOf(server.getLocalPort()));

			LoggerContext context = load("logback-spring-prd.xml");
			try {
				Logger logger = context.getLogger("org.asura.logstash.profile-it");
				logger.info("prd 冒烟日志");

				String json = acceptOneLine(server);

				assertThat(json).startsWith("{").endsWith("}");
				assertThat(json).contains("\"message\":\"prd 冒烟日志\"");
				assertThat(json).contains("\"level\":\"INFO\"");
			}
			finally {
				context.stop();
			}
		}
	}

	private LoggerContext load(String resource) throws Exception {
		LoggerContext ctx = new LoggerContext();
		ctx.setName("profile-it-" + resource);
		ctx.setMDCAdapter(new LogbackMDCAdapter());

		JoranConfigurator configurator = new JoranConfigurator();
		configurator.setContext(ctx);
		configurator.doConfigure(getClass().getClassLoader().getResource(resource));

		assertThat(ctx.getStatusManager().getCopyOfStatusList())
			.as("logback 配置加载不应有 ERROR 级别的状态")
			.noneMatch(status -> status.getLevel() == Status.ERROR);
		return ctx;
	}

	private String acceptOneLine(ServerSocket server) throws IOException {
		server.setSoTimeout((int) TIMEOUT.toMillis());
		try (Socket socket = server.accept()) {
			socket.setSoTimeout((int) TIMEOUT.toMillis());
			BufferedReader reader = new BufferedReader(
					new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
			return reader.readLine();
		}
	}

}