package org.asura.log.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.PostConstruct;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Component;

/**
 * 请求指标收集器。
 *
 * <p>原来这里有个把毫秒当秒用的 bug：
 * {@code Timer.record(Duration.ofSeconds((long) costMs))} —— 602ms 的请求被记成 602 秒，
 * 放大 1000 倍；不到 1ms 的请求被 {@code (long)} 截成 0，直接丢失。
 * Prometheus 上的 {@code _sum} 看起来一直在涨，但数值全错，没有对照就发现不了。
 *
 * <p>现在直接收纳秒，交给 {@link Timer#record(long, java.util.concurrent.TimeUnit)}，
 * 不经过任何手写的单位换算。
 */
@Component
public class RequestMetrics {

	private final MeterRegistry meterRegistry;

	private final AtomicInteger activeRequests = new AtomicInteger(0);

	/** Timer 按 requestKey 缓存：Micrometer 的 register 本身幂等，但每次请求都查一遍没意义。 */
	private final Map<String, Timer> timers = new ConcurrentHashMap<>();

	private final Map<String, Counter> exceptionCounters = new ConcurrentHashMap<>();

	public RequestMetrics(MeterRegistry meterRegistry) {
		this.meterRegistry = meterRegistry;
	}

	@PostConstruct
	public void init() {
		Gauge.builder("http.request.active", activeRequests, AtomicInteger::get)
			.description("当前正在处理的请求数")
			.register(meterRegistry);
	}

	/**
	 * 记一次请求。
	 *
	 * @param requestKey 形如 {@code GET:/api/user}
	 * @param nanos      耗时（纳秒）
	 * @param failed     是否以异常结束
	 */
	public void recordRequest(String requestKey, long nanos, boolean failed) {
		timers.computeIfAbsent(requestKey, key -> Timer.builder("http.request.duration")
			.tag("request", key)
			.description("请求处理耗时")
			.register(meterRegistry)).record(nanos, java.util.concurrent.TimeUnit.NANOSECONDS);

		if (failed) {
			exceptionCounters.computeIfAbsent(requestKey, key -> Counter.builder("http.request.exception")
				.tag("request", key)
				.description("以异常结束的请求数")
				.register(meterRegistry)).increment();
		}
	}

	public void incrementActiveRequests() {
		activeRequests.incrementAndGet();
	}

	public void decrementActiveRequests() {
		activeRequests.decrementAndGet();
	}

	public int activeRequests() {
		return activeRequests.get();
	}

}
