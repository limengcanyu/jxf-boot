package org.asura.webflux.service;

import java.time.Duration;
import java.util.concurrent.TimeoutException;
import org.asura.webflux.config.WebfluxProperties;
import org.asura.webflux.domain.RoomProfile;
import org.asura.webflux.domain.RoomSummary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * 机房聚合：并行取温度与告警数，超时降级。
 *
 * <p>这里的 {@code Mono.delay} 在真实项目里换成两个 {@code WebClient} 调用，
 * 组合方式一字不用改——{@code Mono.zip} 天然并行，不依赖线程池大小。</p>
 *
 * <p>{@code timeout} 必须在 {@code zip} 之后、{@code onErrorResume} 之前：
 * 超时是对整条聚合链路的约束，逐个下游设超时要写很多遍，而且漏一个就等于没设。</p>
 */
@Service
public class RoomAggregator {

    private static final Logger log = LoggerFactory.getLogger(RoomAggregator.class);

    private final RoomCatalog catalog;
    private final WebfluxProperties properties;

    public RoomAggregator(RoomCatalog catalog, WebfluxProperties properties) {
        this.catalog = catalog;
        this.properties = properties;
    }

    public Mono<RoomSummary> summarize(String roomId) {
        RoomProfile profile = catalog.require(roomId);
        Duration timeout = Duration.ofMillis(properties.downstreamTimeoutMillis());

        Mono<Double> temperature = Mono.delay(Duration.ofMillis(profile.sensorLatencyMillis()))
                .thenReturn(profile.baselineCelsius());
        Mono<Long> alerts = Mono.delay(Duration.ofMillis(Math.max(1, profile.sensorLatencyMillis() / 2)))
                .thenReturn(expectedAlerts(profile));

        return Mono.zip(temperature, alerts)
                .map(pair -> RoomSummary.live(profile, pair.getT1(), pair.getT2()))
                .timeout(timeout)
                .onErrorResume(TimeoutException.class, error -> {
                    log.warn("聚合超时，转降级: room={}, timeout={}ms", roomId, timeout.toMillis());
                    return Mono.just(RoomSummary.degraded(profile));
                });
    }

    /** 告警数与温度偏离阈值的程度挂钩：越热越多，便于断言。 */
    static long expectedAlerts(RoomProfile profile) {
        double over = profile.baselineCelsius() - profile.thresholdCelsius();
        return over <= 0 ? 0L : Math.round(over) * 2;
    }
}
