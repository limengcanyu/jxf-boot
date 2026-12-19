package org.asura.log.metrics;

import java.util.concurrent.TimeUnit;

import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 盯单位：原来 {@code record(Duration.ofSeconds((long) costMs))} 把毫秒当秒，
 * 602ms 记成 602 秒（放大 1000 倍），不到 1ms 记成 0（丢失）。
 */
class RequestMetricsTest {

	private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

	private final RequestMetrics metrics = new RequestMetrics(registry);

	@Test
	@DisplayName("602 毫秒记成 0.602 秒，不是 602 秒")
	void recordsMillisecondsAsSeconds() {
		metrics.init();

		metrics.recordRequest("GET:/api/test/delay", TimeUnit.MILLISECONDS.toNanos(602), false);

		Timer timer = registry.find("http.request.duration").tag("request", "GET:/api/test/delay").timer();
		assertThat(timer).isNotNull();
		assertThat(timer.count()).isEqualTo(1);
		assertThat(timer.totalTime(TimeUnit.SECONDS)).isBetween(0.601, 0.603);
	}

	@Test
	@DisplayName("亚毫秒请求不会被截成 0")
	void keepsSubMillisecondRequests() {
		metrics.init();

		metrics.recordRequest("GET:/api/test/basic", 350_000L, false);

		Timer timer = registry.find("http.request.duration").tag("request", "GET:/api/test/basic").timer();
		assertThat(timer).isNotNull();
		assertThat(timer.totalTime(TimeUnit.NANOSECONDS)).isEqualTo(350_000L);
	}

	@Test
	@DisplayName("同一个接口多次请求累加到同一个 Timer 上")
	void accumulatesOnSameTimer() {
		metrics.init();

		metrics.recordRequest("GET:/api/test/basic", TimeUnit.MILLISECONDS.toNanos(10), false);
		metrics.recordRequest("GET:/api/test/basic", TimeUnit.MILLISECONDS.toNanos(20), false);

		Timer timer = registry.find("http.request.duration").tag("request", "GET:/api/test/basic").timer();
		assertThat(timer).isNotNull();
		assertThat(timer.count()).isEqualTo(2);
		assertThat(timer.totalTime(TimeUnit.MILLISECONDS)).isCloseTo(30.0, org.assertj.core.data.Offset.offset(0.5));
	}

	@Test
	@DisplayName("失败请求才计异常数")
	void countsFailuresOnly() {
		metrics.init();

		metrics.recordRequest("GET:/a", TimeUnit.MILLISECONDS.toNanos(5), false);
		metrics.recordRequest("GET:/b", TimeUnit.MILLISECONDS.toNanos(5), true);

		assertThat(registry.find("http.request.exception").tag("request", "GET:/a").counter()).isNull();
		assertThat(registry.find("http.request.exception").tag("request", "GET:/b").counter().count()).isEqualTo(1.0);
	}

	@Test
	@DisplayName("活跃请求数进出成对")
	void tracksActiveRequests() {
		metrics.init();

		metrics.incrementActiveRequests();
		metrics.incrementActiveRequests();
		assertThat(metrics.activeRequests()).isEqualTo(2);

		metrics.decrementActiveRequests();
		metrics.decrementActiveRequests();
		assertThat(metrics.activeRequests()).isZero();
	}

}
