package org.asura.logstash.health;

import java.io.IOException;
import java.net.ServerSocket;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import net.logstash.logback.appender.LogstashTcpSocketAppender;
import net.logstash.logback.encoder.LogstashEncoder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 健康检查的三个状态，各自用真的 appender 验：不 mock 连接状态，
 * 因为"连上没连上"正是要验的东西。
 */
class LogstashHealthIndicatorTest {

	private final LoggerContext context = newContext();

	private LogstashTcpSocketAppender appender;

	private static LoggerContext newContext() {
		LoggerContext ctx = new LoggerContext();
		ctx.setMDCAdapter(new LogbackMDCAdapter());
		return ctx;
	}

	@AfterEach
	void tearDown() {
		if (appender != null) {
			appender.stop();
			context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).detachAppender(LogstashHealthIndicator.APPENDER_NAME);
		}
		context.stop();
	}

	@Test
	@DisplayName("dev profile 没挂 LOGSTASH appender：UP，但明确写 enabled=false")
	void upWhenAppenderAbsent() {
		Health health = new LogstashHealthIndicator(() -> context).health();

		assertThat(health.getStatus()).isEqualTo(Status.UP);
		assertThat(health.getDetails()).containsEntry("enabled", false);
		assertThat(health.getDetails().get("reason").toString()).contains("只打控制台");
	}

	@Test
	@DisplayName("挂了 appender 但 Logstash 端口不通：DOWN，并给出目标地址与重连间隔")
	void downWhenNotConnected() throws IOException {
		// 先占一个端口再关掉，保证这个端口上一定没人监听
		int deadPort;
		try (ServerSocket probe = new ServerSocket(0)) {
			deadPort = probe.getLocalPort();
		}
		attach("127.0.0.1:" + deadPort);

		Health health = new LogstashHealthIndicator(() -> context).health();

		assertThat(health.getStatus()).isEqualTo(Status.DOWN);
		assertThat(health.getDetails()).containsEntry("enabled", true);
		assertThat(health.getDetails().get("reason").toString()).contains("日志正在丢弃");
		assertThat(health.getDetails().get("destinations").toString()).contains(String.valueOf(deadPort));
	}

	@Test
	@DisplayName("Logstash 端口通：UP，并给出当前连接的地址")
	void upWhenConnected() throws Exception {
		try (ServerSocket server = new ServerSocket(0)) {
			attach("127.0.0.1:" + server.getLocalPort());

			// appender 是异步建连的，等它把 socket 建起来
			awaitConnected();

			Health health = new LogstashHealthIndicator(() -> context).health();

			assertThat(health.getStatus()).isEqualTo(Status.UP);
			assertThat(health.getDetails()).containsEntry("enabled", true);
			assertThat(health.getDetails().get("destination").toString())
				.contains(String.valueOf(server.getLocalPort()));
		}
	}

	@Test
	@DisplayName("LOGSTASH appender 类型不对时 DOWN，而不是假装连上了")
	void downWhenAppenderIsNotTcp() {
		ch.qos.logback.core.ConsoleAppender<ch.qos.logback.classic.spi.ILoggingEvent> wrong =
				new ch.qos.logback.core.ConsoleAppender<>();
		wrong.setContext(context);
		wrong.setName(LogstashHealthIndicator.APPENDER_NAME);
		wrong.start();
		context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).addAppender(wrong);

		Health health = new LogstashHealthIndicator(() -> context).health();

		assertThat(health.getStatus()).isEqualTo(Status.DOWN);
		assertThat(health.getDetails().get("reason").toString()).contains("不是 LogstashTcpSocketAppender");
	}

	private void attach(String destination) {
		appender = new LogstashTcpSocketAppender();
		appender.setContext(context);
		appender.setName(LogstashHealthIndicator.APPENDER_NAME);
		appender.addDestination(destination);
		appender.setEncoder(new LogstashEncoder());
		appender.start();
		context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).addAppender(appender);
	}

	private void awaitConnected() throws InterruptedException {
		long deadline = System.currentTimeMillis() + 15_000;
		while (System.currentTimeMillis() < deadline) {
			if (appender.getConnectedDestination().isPresent()) {
				return;
			}
			Thread.sleep(50);
		}
		throw new AssertionError("15 秒内没有连上，健康检查用例无法继续");
	}


	@Test
	@DisplayName("没有 LoggerContext 时 UNKNOWN，不是假装 UP")
	void unknownWhenNoContext() {
		Health health = new LogstashHealthIndicator(() -> null).health();

		assertThat(health.getStatus()).isEqualTo(Status.UNKNOWN);
		assertThat(health.getDetails().get("reason").toString()).contains("未初始化");
	}

	@Test
	@DisplayName("appender 挂了但没 start：DOWN，而不是按「已连接」处理")
	void downWhenAppenderNotStarted() {
		appender = new LogstashTcpSocketAppender();
		appender.setContext(context);
		appender.setName(LogstashHealthIndicator.APPENDER_NAME);
		appender.addDestination("127.0.0.1:5999");
		appender.setEncoder(new LogstashEncoder());
		// 故意不调用 start()
		context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).addAppender(appender);

		Health health = new LogstashHealthIndicator(() -> context).health();

		assertThat(health.getStatus()).isEqualTo(Status.DOWN);
		assertThat(health.getDetails().get("reason").toString()).contains("未启动");
	}

	@Test
	@DisplayName("无参构造拿的是全局 LoggerContext，能正常给出结论")
	void defaultConstructorUsesGlobalContext() {
		Health health = new LogstashHealthIndicator().health();

		assertThat(health).isNotNull();
		assertThat(health.getStatus()).isIn(Status.UP, Status.DOWN, Status.UNKNOWN);
	}

}
