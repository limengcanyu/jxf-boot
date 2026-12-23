package org.asura.webflux.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.asura.webflux.domain.RoomProfile;
import org.asura.webflux.domain.SensorReading;
import org.asura.webflux.config.ReadingStreamHealthIndicator;
import org.asura.webflux.config.WebfluxProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;

/**
 * 健康检查要能反映"采样循环是否还活着"。
 *
 * <p>放在 {@code service} 包而不是 {@code config} 包：{@code start()} / {@code stop()} 是包级方法
 * （生产代码只想让 {@code @PostConstruct} 调），测试要驱动真实定时器就得和它同包。
 *
 * <p>用真实的 {@link ReadingStream}，不 mock：{@code producerAlive()} 的真值来自
 * {@code Flux.interval(...).subscribe(...)} 返回的 {@link reactor.core.Disposable}，
 * mock 出来只能证明"我调了这个 getter"，证明不了"停了之后它真的变 false"。
 */
class ReadingStreamHealthIndicatorTest {

    private final RoomCatalog catalog = new RoomCatalog();

    @Test
    @DisplayName("采样循环在跑：UP，details 带丢包与失败计数")
    void upWhileProducerRuns() {
        ReadingStream stream = new ReadingStream(new WebfluxProperties(100, 8, 200, 10, 100), catalog);
        stream.start();
        try {
            Health health = new ReadingStreamHealthIndicator(stream).health();

            assertThat(health.getStatus()).isEqualTo(Status.UP);
            assertThat(health.getDetails()).containsEntry("producerAlive", true)
                    .containsKeys("activeSubscribers", "dropped", "publishFailures");
        } finally {
            stream.stop();
        }
    }

    @Test
    @DisplayName("采样循环停了：DOWN，而不是继续报 UP 让探针以为一切正常")
    void downAfterProducerStops() {
        ReadingStream stream = new ReadingStream(new WebfluxProperties(100, 8, 200, 10, 100), catalog);
        stream.start();
        stream.stop();

        Health health = new ReadingStreamHealthIndicator(stream).health();

        assertThat(health.getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.getDetails()).containsEntry("producerAlive", false);
    }

    @Test
    @DisplayName("丢包与推送失败不把实例判死：慢客户端丢几条是设计内行为")
    void droppedEventsDoNotFailHealth() {
        ReadingStream stream = new ReadingStream(new WebfluxProperties(100, 8, 200, 10, 100), catalog);
        stream.start();
        try {
            // 没人订阅时推送会被静默丢弃（FAIL_ZERO_SUBSCRIBER 不计失败），这里只是让计数器动起来
            stream.publish(SensorReading.of(new RoomProfile("nj-1", "南阳一号机房", 28.0, 24.5, 30), 24.6));

            Health health = new ReadingStreamHealthIndicator(stream).health();

            assertThat(health.getStatus()).isEqualTo(Status.UP);
        } finally {
            stream.stop();
        }
    }
}
