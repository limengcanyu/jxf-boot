package org.asura.webflux.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.function.BooleanSupplier;
import org.asura.webflux.config.WebfluxProperties;
import org.asura.webflux.domain.RoomProfile;
import org.asura.webflux.domain.SensorReading;
import org.asura.webflux.testsupport.RecordingSubscriber;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 生产循环：{@code start()} 起一个 interval，每 tick 给每个机房推一条采样。
 *
 * <p>这一块是唯一必须靠真实时间的测试（间隔 20ms，等到第一条就算通过，不 sleep 固定时长），
 * 因为 {@code Flux.interval} 本身就是时间驱动的，换成虚拟时间就只能测到"订阅了"。
 * 采样值的范围与精度也在这里顺手钉住——{@code Math.round(x * 10) / 10} 少写一个零，
 * 温度就变成 24.5xx 的毛刺值。
 */
class ReadingStreamProducerTest {

    private final WebfluxProperties properties = new WebfluxProperties(20, 8, 200, 10, 100);
    private final RoomCatalog catalog = new RoomCatalog();
    private final ReadingStream stream = new ReadingStream(properties, catalog);

    @AfterEach
    void tearDown() {
        stream.stop();
    }

    @Test
    @DisplayName("start 之后每个机房都在推：订阅任意一个机房都能收到数据")
    void producesReadingsForEveryRoom() {
        RecordingSubscriber<SensorReading> nj1 = stream.readings("nj-1").subscribeWith(new RecordingSubscriber<>(100));
        RecordingSubscriber<SensorReading> sh1 = stream.readings("sh-1").subscribeWith(new RecordingSubscriber<>(100));

        stream.start();

        awaitUntil(() -> !nj1.values().isEmpty() && !sh1.values().isEmpty());
        stream.stop();

        assertThat(nj1.values()).isNotEmpty();
        assertThat(sh1.values()).isNotEmpty().allSatisfy(
                reading -> assertThat(reading.roomId()).isEqualTo("sh-1"));
    }

    @Test
    @DisplayName("采样值在基准温度 ±1.5 之间，且只保留一位小数")
    void samplesAroundBaselineWithOneDecimal() {
        RoomProfile nj1Profile = catalog.require("nj-1");
        RecordingSubscriber<SensorReading> subscriber = stream.readings("nj-1").subscribeWith(new RecordingSubscriber<>(100));

        stream.start();
        awaitUntil(() -> !subscriber.values().isEmpty());
        // 先停生产再断言：断言期间数据还在变，任何"条数/内容"的结论都不稳定
        stream.stop();

        assertThat(subscriber.values()).allSatisfy(reading -> {
            assertThat(reading.celsius()).isBetween(23.0, 26.0);
            assertThat(java.math.BigDecimal.valueOf(reading.celsius()).scale())
                    .as("只保留一位小数")
                    .isLessThanOrEqualTo(1);
            assertThat(reading.overheating()).isEqualTo(reading.celsius() > nj1Profile.thresholdCelsius());
            assertThat(reading.atEpochMilli()).isPositive();
        });
    }

    @Test
    @DisplayName("stop 之后生产循环被 dispose，订阅者收到 complete 且不再有新数据")
    void stopDisposesProducer() {
        RecordingSubscriber<SensorReading> subscriber = stream.readings("nj-1").subscribeWith(new RecordingSubscriber<>(100));
        stream.start();
        awaitUntil(() -> !subscriber.values().isEmpty());

        stream.stop();
        int afterStop = subscriber.values().size();
        sleep(120);

        assertThat(subscriber.values()).hasSize(afterStop);
        assertThat(subscriber.completed()).isTrue();
        assertThat(stream.activeSubscribers()).isZero();
    }

    @Test
    @DisplayName("某一轮采样抛异常不会杀掉循环：下一轮照常推，失败次数被记下来")
    void survivesFailingTick() {
        RoomCatalog flaky = mock(RoomCatalog.class);
        when(flaky.all())
                .thenThrow(new IllegalStateException("下游抖动"))
                .thenReturn(List.of(catalog.require("nj-1")));
        ReadingStream resilient = new ReadingStream(properties, flaky);

        RecordingSubscriber<SensorReading> subscriber =
                resilient.readings("nj-1").subscribeWith(new RecordingSubscriber<>(100));
        resilient.start();
        awaitUntil(() -> !subscriber.values().isEmpty());
        resilient.stop();

        // 第一轮抛异常、之后正常：能收到数据就证明 interval 没被取消
        assertThat(subscriber.values()).isNotEmpty();
        assertThat(resilient.productionFailures()).isGreaterThanOrEqualTo(1L);
        assertThat(resilient.producerAlive()).isFalse();
    }

    @Test
    @DisplayName("producerAlive：启动前 false、启动后 true、stop 后 false")
    void reportsProducerLiveness() {
        assertThat(stream.producerAlive()).isFalse();

        stream.start();
        assertThat(stream.producerAlive()).isTrue();
        assertThat(stream.productionFailures()).isZero();

        stream.stop();
        assertThat(stream.producerAlive()).isFalse();
    }

    @Test
    @DisplayName("interval 自己报错时只记 ERROR 日志，不把异常抛给调用方")
    void handlesProducerError() {
        assertThatCode(() -> stream.onProducerError(new IllegalStateException("interval 挂了")))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("stop 可以重复调用：容器关闭时 @PreDestroy 与测试的 tearDown 都会碰它")
    void stopIsIdempotent() {
        stream.start();

        assertThatCode(() -> {
            stream.stop();
            stream.stop();
        }).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("停机后再 publish 只记一条 debug，不抛异常也不计入丢弃")
    void publishAfterStopIsHarmless() {
        stream.start();
        stream.stop();

        assertThatCode(() -> stream.publish(new SensorReading("nj-1", 24.8, false, 1L)))
                .doesNotThrowAnyException();
        assertThat(stream.droppedCount()).isZero();
    }

    private static void awaitUntil(BooleanSupplier condition) {
        long deadline = System.nanoTime() + 2_000_000_000L;
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            sleep(10);
        }
        throw new AssertionError("等待超时：生产循环没有在 2 秒内推出数据");
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("测试线程被中断", exception);
        }
    }
}