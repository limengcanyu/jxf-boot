package org.asura.webflux.service;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.asura.webflux.config.WebfluxProperties;
import org.asura.webflux.domain.RoomProfile;
import org.asura.webflux.domain.SensorReading;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import reactor.core.Disposable;
import reactor.core.publisher.BufferOverflowStrategy;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/**
 * 每机房一条热流：生产者按固定间隔推读数，任何数量的订阅者共享同一份数据。
 *
 * <p>三件事是 WebFlux 与「轮询接口」最本质的区别：</p>
 * <ol>
 *   <li><b>多播</b>：一个 {@link Sinks.Many} 对上多个订阅者，N 个客户端不会让采样成本变成 N 倍；</li>
 *   <li><b>每个订阅者独立背压</b>：慢客户端只在自己的缓冲里丢数据，不会拖慢别人，
 *       也不会把内存撑爆——丢弃次数还能被统计出来，这正是"降级可见"；</li>
 *   <li><b>取消传播</b>：客户端断开（关浏览器、超时）会取消订阅，{@code doFinally} 能立刻感知，
 *       不需要靠心跳超时去猜。</li>
 * </ol>
 *
 * <p>丢弃策略取 {@code DROP_LATEST}：对监控流来说，最新一条比最老一条有价值，
 * 丢掉尾巴上的数据比丢掉开头更合理。</p>
 */
@Service
public class ReadingStream {

    private static final Logger log = LoggerFactory.getLogger(ReadingStream.class);

    private final WebfluxProperties properties;
    private final RoomCatalog catalog;
    private final Map<String, Sinks.Many<SensorReading>> sinks = new ConcurrentHashMap<>();
    private final AtomicLong dropped = new AtomicLong();
    private final AtomicLong subscriptions = new AtomicLong();
    private final AtomicLong closed = new AtomicLong();
    private final AtomicInteger activeSubscribers = new AtomicInteger();
    private final AtomicLong productionFailures = new AtomicLong();
    private final AtomicLong publishFailures = new AtomicLong();

    private volatile Disposable producer;

    public ReadingStream(WebfluxProperties properties, RoomCatalog catalog) {
        this.properties = properties;
        this.catalog = catalog;
    }

    /** 某机房的热流。调用方负责 {@code take(n)} 或取消，否则会一直推。 */
    public Flux<SensorReading> readings(String roomId) {
        return sinkFor(roomId).asFlux()
                // 背压落在这里：每个订阅者一份缓冲，满了按 DROP_LATEST 丢并计数
                .onBackpressureBuffer(properties.bufferSize(), dropped -> this.dropped.incrementAndGet(),
                        BufferOverflowStrategy.DROP_LATEST)
                .doOnSubscribe(subscription -> {
                    subscriptions.incrementAndGet();
                    activeSubscribers.incrementAndGet();
                })
                // 取满 n 条（take 收尾）和客户端断开都会走到这里，服务端无法区分，
                // 所以统一记成"订阅已结束"，不去猜对方是哪种结束方式
                .doFinally(signal -> {
                    closed.incrementAndGet();
                    activeSubscribers.decrementAndGet();
                });
    }

    /**
     * 发布一条读数。生产循环和测试都走这里，测试因此不需要等真实时间。
     *
     * <p>推送失败要计数，不能只打一条 debug：{@code FAIL_TERMINATED}（流已结束）之后
     * 每一轮采样都会失败，表现为"服务健康、stats 全 0、就是没有数据"。
     * {@code FAIL_ZERO_SUBSCRIBER} 不算失败——没人订阅本来就该丢。</p>
     */
    public void publish(SensorReading reading) {
        Sinks.EmitResult result = sinkFor(reading.roomId()).tryEmitNext(reading);
        if (result.isFailure() && result != Sinks.EmitResult.FAIL_ZERO_SUBSCRIBER) {
            publishFailures.incrementAndGet();
            log.debug("推送读数失败: room={}, result={}", reading.roomId(), result);
        }
    }

    /** 已终止的流上继续推送的次数。非 0 说明有人在往关掉的流里写数据。 */
    public long publishFailures() {
        return publishFailures.get();
    }

    public long droppedCount() {
        return dropped.get();
    }

    public long totalSubscriptions() {
        return subscriptions.get();
    }

    public long closedSubscriptions() {
        return closed.get();
    }

    public int activeSubscribers() {
        return activeSubscribers.get();
    }

    /** 采样循环是否还在跑。{@code false} 表示服务还活着但已经不再产生新读数。 */
    public boolean producerAlive() {
        Disposable current = producer;
        return current != null && !current.isDisposed();
    }

    /** 单轮采样失败次数。失败被吞掉是为了让循环活着，所以必须能被看到。 */
    public long productionFailures() {
        return productionFailures.get();
    }

    /** 启动生产循环。@PostConstruct 里调，测试里不调，靠 publish 手工驱动。 */
    @PostConstruct
    void start() {
        producer = Flux.interval(Duration.ofMillis(properties.intervalMillis()))
                // 隔一层 tick()：LambdaSubscriber 遇到异常会取消整条 interval 订阅，
                // 于是一次抖动（下游超时、序列化失败）就让采样永久停掉，而服务仍然健康、
                // /api/stats 也照样返回 200——这种"静默停摆"比直接报错难查得多
                .subscribe(tick -> tick(), this::onProducerError);
    }

    /**
     * interval 本身出错才会走到这里。{@link #tick()} 已经吞掉了业务异常，所以这条路径是防御性的；
     * 真发生时至少要有 ERROR 日志，而不是让 Reactor 吐一句 onErrorDropped 就结束。
     */
    void onProducerError(Throwable error) {
        log.error("采样循环终止，不再产生新读数", error);
    }

    /**
     * 单轮采样：一个机房出错不影响同一轮其它机房，也不影响下一轮。
     *
     * <p>失败计数走 {@link #productionFailures()} 并被 {@code /api/stats} 暴露，
     * 否则"吞掉异常"就等于"把问题藏起来"。</p>
     */
    void tick() {
        try {
            catalog.all().forEach(this::sampleOne);
        } catch (RuntimeException error) {
            productionFailures.incrementAndGet();
            log.warn("本轮采样未能开始，跳过: {}", error.toString());
        }
    }

    /**
     * 单个机房的采样，失败只记自己。
     *
     * <p>改前整个 {@code forEach} 包在一个 try 里：第一个机房抛了（温度越界、配置写错、
     * 真实场景里是某个传感器返回值解析失败），同一轮排在它后面的机房一条数据都拿不到，
     * 而 {@code productionFailures} 只加 1。采样间隔 8ms 时看不出来，
     * 间隔配成 30s 就是"半分钟里一半机房没有数据"，只能靠人盯日志。
     * 隔离必须做到机房粒度：一个坏了只影响它自己这一轮。</p>
     */
    private void sampleOne(RoomProfile profile) {
        try {
            publish(sample(profile));
        } catch (RuntimeException error) {
            productionFailures.incrementAndGet();
            log.warn("机房采样失败，跳过本轮: room={}, {}", profile.roomId(), error.toString());
        }
    }

    @PreDestroy
    void stop() {
        if (producer != null) {
            producer.dispose();
        }
        sinks.values().forEach(sink -> sink.tryEmitComplete());
    }

    private Sinks.Many<SensorReading> sinkFor(String roomId) {
        return sinks.computeIfAbsent(roomId, key -> Sinks.many().multicast().directBestEffort());
    }

    /** 在基准温度上下抖动 ±1.5℃，保留一位小数。 */
    private static SensorReading sample(RoomProfile profile) {
        double jitter = ThreadLocalRandom.current().nextDouble(-1.5, 1.5);
        double celsius = Math.round((profile.baselineCelsius() + jitter) * 10.0) / 10.0;
        return SensorReading.of(profile, celsius);
    }
}
