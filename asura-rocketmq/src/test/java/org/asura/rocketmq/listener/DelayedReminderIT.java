package org.asura.rocketmq.listener;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.asura.rocketmq.AbstractParcelIT;
import org.asura.rocketmq.domain.AlertKind;
import org.asura.rocketmq.domain.ReceivedAlert;
import org.asura.rocketmq.domain.TraceStatus;
import org.asura.test.Wait;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 延迟消息：发出去的时候不可见，到点后才被消费。
 *
 * <p>延迟级别 3 对应 10 秒，这个测试需要等满 10 秒，超时给到 40 秒。</p>
 */
class DelayedReminderIT extends AbstractParcelIT {

    private static final long EXPECTED_DELAY_MILLIS = 10_000L;

    @Test
    @DisplayName("REMINDER 立刻不可见，约 10 秒后才进告警收件箱")
    void shouldDeliverReminderOnlyAfterDelay() {
        String waybill = newWaybill();

        publisher.publishReminder(trace(waybill, 1, TraceStatus.IN_TRANSIT));

        // 刚发完的瞬间不应该被消费到——如果这里就出现，说明延迟级别没生效
        assertThat(inbox.byKind(AlertKind.REMINDER))
                .noneMatch(alert -> alert.waybillNo().equals(waybill));

        Wait.until(() -> inbox.byKind(AlertKind.REMINDER).stream()
                .anyMatch(alert -> alert.waybillNo().equals(waybill)),
                Duration.ofSeconds(40), "延迟提醒应在 10 秒后出现");

        ReceivedAlert reminder = inbox.byKind(AlertKind.REMINDER).stream()
                .filter(alert -> alert.waybillNo().equals(waybill))
                .findFirst()
                .orElseThrow();

        // 允许一点抖动，但必须明显大于 0，证明不是立刻投递的
        assertThat(reminder.deliveryDelayMillis()).isGreaterThanOrEqualTo(EXPECTED_DELAY_MILLIS - 1_000L);
    }

    @Test
    @DisplayName("普通轨迹与延迟提醒使用不同标签，互不串流")
    void shouldNotLeakTraceIntoReminderInbox() {
        String waybill = newWaybill();

        publisher.publishTrace(trace(waybill, 1, TraceStatus.PICKED_UP));

        Wait.until(() -> projection.find(waybill).isPresent(), WAIT, "轨迹应被消费");

        assertThat(inbox.byKind(AlertKind.REMINDER))
                .noneMatch(alert -> alert.waybillNo().equals(waybill));
    }
}
