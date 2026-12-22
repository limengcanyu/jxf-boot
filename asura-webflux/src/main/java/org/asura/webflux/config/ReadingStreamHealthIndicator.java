package org.asura.webflux.config;

import org.asura.webflux.service.ReadingStream;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * 把"采样循环是否还活着"接进 {@code /actuator/health}。
 *
 * <p>改前 {@code /actuator/health} 永远 UP：这个接口只反映 Spring 上下文起没起来，
 * 而 {@link ReadingStream} 的定时器可能已经不在了——采样循环被 {@code onProducerError}
 * 记一条 ERROR、{@code producer} 变成 disposed，服务依旧"健康"、{@code /api/stats} 也照样 200，
 * 只是不再产生任何新读数。K8s 探针读到 UP 就不会重启它，这种静默停摆只能靠人盯日志发现。</p>
 *
 * <p>判定只看 {@code producerAlive()}：它 false 说明"不再产生数据"，这是真正的 DOWN。
 * 丢包数、失败数放进 details 供排查，不作为 DOWN 的依据——慢客户端丢几条是设计内行为，
 * 让它把整个实例判死，滚动发布会反复重启。</p>
 *
 * <p>注意 {@code management.endpoint.health.show-details: never} 时匿名请求只看得到
 * UP/DOWN，details 要本地调试或内网探针才看得到；这是有意的，与其它模块一致。</p>
 */
// bean 名必须避开 "readingStream"：那是 ReadingStream 的默认名，同名会让容器启动直接抛
// ConflictingBeanDefinitionException（单测不走容器发现不了，StreamApiIT 一跑就炸）
@Component("readingStreamHealth")
public class ReadingStreamHealthIndicator implements HealthIndicator {

    private final ReadingStream stream;

    public ReadingStreamHealthIndicator(ReadingStream stream) {
        this.stream = stream;
    }

    @Override
    public Health health() {
        boolean alive = stream.producerAlive();
        return (alive ? Health.up() : Health.down())
                .withDetail("producerAlive", alive)
                .withDetail("activeSubscribers", stream.activeSubscribers())
                .withDetail("dropped", stream.droppedCount())
                .withDetail("publishFailures", stream.publishFailures())
                .withDetail("productionFailures", stream.productionFailures())
                .build();
    }
}
