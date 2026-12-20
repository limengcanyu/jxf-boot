package org.asura.webflux.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.asura.webflux.config.WebfluxProperties;
import org.asura.webflux.domain.SensorReading;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.asura.webflux.testsupport.RecordingSubscriber;

/**
 * 不起 Spring：直接 new 出服务，用 {@link ReadingStream#publish} 手工推数据，
 * 时间完全由测试控制，不需要 sleep。
 */
class ReadingStreamTest {

    private final WebfluxProperties properties = new WebfluxProperties(100, 8, 200, 10, 100);
    private final ReadingStream stream = new ReadingStream(properties, new RoomCatalog());

    @AfterEach
    void tearDown() {
        stream.stop();
    }

    @Test
    void multicastsSameReadingToEverySubscriber() {
        RecordingSubscriber<SensorReading> first = stream.readings("nj-1").subscribeWith(new RecordingSubscriber<>(10));
        RecordingSubscriber<SensorReading> second = stream.readings("nj-1").subscribeWith(new RecordingSubscriber<>(10));

        stream.publish(new SensorReading("nj-1", 24.8, false, 1L));

        assertThat(first.values()).hasSize(1);
        assertThat(second.values()).hasSize(1);
        assertThat(first.values().get(0)).isEqualTo(second.values().get(0));
        assertThat(stream.totalSubscriptions()).isEqualTo(2L);
    }

    @Test
    void keepsStreamsPerRoomSeparate() {
        RecordingSubscriber<SensorReading> nj1 = stream.readings("nj-1").subscribeWith(new RecordingSubscriber<>(10));
        RecordingSubscriber<SensorReading> nj2 = stream.readings("nj-2").subscribeWith(new RecordingSubscriber<>(10));

        stream.publish(new SensorReading("nj-1", 24.8, false, 1L));

        assertThat(nj1.values()).hasSize(1);
        assertThat(nj2.values()).isEmpty();
    }

    @Test
    void dropsOldestFreeWhenSubscriberStopsRequesting() {
        RecordingSubscriber<SensorReading> subscriber =
                stream.readings("nj-1").subscribeWith(new RecordingSubscriber<>(0));

        for (int i = 0; i < 20; i++) {
            stream.publish(new SensorReading("nj-1", 24.0 + i, false, i + 1L));
        }

        // 缓冲 8 条，其余 12 条按 DROP_LATEST 丢掉并计数
        assertThat(stream.droppedCount()).isEqualTo(12L);

        subscriber.requestMore(1);
        assertThat(subscriber.values()).hasSize(1);
        // 保留下来的第一条是最早那条，被丢的是尾巴
        assertThat(subscriber.values().get(0).celsius()).isEqualTo(24.0);
    }

    @Test
    void tracksActiveSubscribersUntilCancel() {
        RecordingSubscriber<SensorReading> subscriber = stream.readings("nj-1").subscribeWith(new RecordingSubscriber<>(10));
        assertThat(stream.activeSubscribers()).isEqualTo(1);

        subscriber.cancel();
        assertThat(stream.activeSubscribers()).isZero();
        assertThat(stream.closedSubscriptions()).isEqualTo(1L);
    }

    @Test
    void completesSubscribersOnStop() {
        RecordingSubscriber<SensorReading> subscriber = stream.readings("nj-1").subscribeWith(new RecordingSubscriber<>(10));

        stream.publish(new SensorReading("nj-1", 24.8, false, 1L));
        stream.stop();

        assertThat(subscriber.values()).hasSize(1);
        assertThat(subscriber.completed()).isTrue();
        assertThat(stream.activeSubscribers()).isZero();
    }

    @Test
    void publishingWithoutSubscriberDoesNotFail() {
        stream.publish(new SensorReading("nj-1", 24.8, false, 1L));

        assertThat(stream.droppedCount()).isZero();
    }
    @Test
    void countsPublishFailuresAfterSinkTerminated() {
        // 没人订阅时推送是正常丢弃（FAIL_ZERO_SUBSCRIBER），不该被算成失败
        stream.publish(new SensorReading("nj-1", 24.8, false, 1L));
        assertThat(stream.publishFailures()).isZero();

        stream.stop();
        stream.publish(new SensorReading("nj-1", 24.9, false, 2L));
        stream.publish(new SensorReading("nj-1", 25.0, false, 3L));

        // 流已终止还继续写：数据一条都到不了订阅者，必须在 /api/stats 里看得见
        assertThat(stream.publishFailures()).isEqualTo(2L);
    }
}
