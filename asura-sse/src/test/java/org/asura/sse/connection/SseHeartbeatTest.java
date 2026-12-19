package org.asura.sse.connection;

import org.asura.sse.config.SseProperties;
import org.asura.sse.service.SseBroadcaster;
import org.asura.test.Wait;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 心跳调度器。
 * <p>
 * 唯一真正致命的行为是"心跳线程里抛异常后调度静默停止"：{@code scheduleAtFixedRate} 一旦任务抛出，
 * 后续轮次全部不再执行，而且日志里只有一条堆栈。所以这里不只测"能跑"，还要测"抛了还能接着跑"。
 */
class SseHeartbeatTest {

    private static final SseProperties PROPERTIES =
            new SseProperties(Duration.ofMinutes(5), Duration.ofMillis(30), 10, List.of("*"));

    private final SseBroadcaster broadcaster = mock(SseBroadcaster.class);

    @Test
    @DisplayName("启动后按间隔反复心跳，count 随轮次增长")
    void startRepeatsHeartbeat() {
        when(broadcaster.heartbeat()).thenReturn(2);
        SseHeartbeat heartbeat = new SseHeartbeat(broadcaster, PROPERTIES);
        try {
            assertThat(heartbeat.count()).isZero();

            heartbeat.start();

            Wait.until(() -> heartbeat.count() >= 2, Duration.ofSeconds(2), "心跳应至少跑两轮");
            verify(broadcaster, atLeast(2)).heartbeat();
        } finally {
            heartbeat.stop();
        }
    }

    @Test
    @DisplayName("心跳抛异常时本轮跳过，但调度继续（不能被静默停掉）")
    void exceptionInBeatDoesNotStopScheduler() {
        when(broadcaster.heartbeat()).thenThrow(new IllegalStateException("boom"));
        SseHeartbeat heartbeat = new SseHeartbeat(broadcaster, PROPERTIES);
        try {
            heartbeat.start();

            // 能观察到两轮以上的调用，说明异常没有让调度停下
            verify(broadcaster, timeout(2000).atLeast(3)).heartbeat();
            // 异常轮次不计入成功轮次
            assertThat(heartbeat.count()).isZero();
        } finally {
            heartbeat.stop();
        }
    }

    @Test
    @DisplayName("stop 之后不再心跳")
    void stopStopsScheduling() {
        when(broadcaster.heartbeat()).thenReturn(0);
        SseHeartbeat heartbeat = new SseHeartbeat(broadcaster, PROPERTIES);
        heartbeat.start();
        Wait.until(() -> heartbeat.count() >= 1, Duration.ofSeconds(2), "应先跑起来");

        heartbeat.stop();
        long afterStop = heartbeat.count();

        sleep(200);
        assertThat(heartbeat.count()).isEqualTo(afterStop);
    }

    @Test
    @DisplayName("容器关闭事件同样会停掉调度（测试里更早生效）")
    void contextClosedStopsScheduling() {
        when(broadcaster.heartbeat()).thenReturn(0);
        SseHeartbeat heartbeat = new SseHeartbeat(broadcaster, PROPERTIES);
        heartbeat.start();
        Wait.until(() -> heartbeat.count() >= 1, Duration.ofSeconds(2), "应先跑起来");

        heartbeat.onShutdown();
        long afterShutdown = heartbeat.count();

        sleep(200);
        assertThat(heartbeat.count()).isEqualTo(afterShutdown);
    }

    @Test
    @DisplayName("心跳间隔为 0：只告警不调度，不能把应用启动搞崩")
    void nonPositiveIntervalIsSkippedInsteadOfCrashingStartup() {
        SseHeartbeat heartbeat = new SseHeartbeat(broadcaster, new SseProperties(
                Duration.ofMinutes(5), Duration.ZERO, 10, List.of("*")));
        try {
            // scheduleAtFixedRate 对非正周期抛 IllegalArgumentException，@PostConstruct 里抛 = 应用起不来
            assertThatCode(heartbeat::start).doesNotThrowAnyException();
            sleep(150);
            assertThat(heartbeat.count()).isZero();
        } finally {
            heartbeat.stop();
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }
}