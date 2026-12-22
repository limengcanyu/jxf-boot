package org.asura.rocketmq.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.asura.rocketmq.domain.AlertKind;
import org.asura.rocketmq.domain.ReceivedAlert;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 收件箱是只读视图，验证「按类型分开看」和「延迟时长可读」这两件运维真正会看的事。
 */
class AlertInboxTest {

    private AlertInbox inbox;

    @BeforeEach
    void setUp() {
        inbox = new AlertInbox();
    }

    private static ReceivedAlert record(AlertKind kind, String waybillNo, long born, long consumed) {
        return new ReceivedAlert(kind, waybillNo, "EXCEPTION @郑州", "MSG-" + waybillNo, born, consumed);
    }

    @Test
    @DisplayName("同一类型可以累加，按类型分别计数")
    void shouldCountByKind() {
        inbox.record(record(AlertKind.ALERT, "WB-1", 0, 10));
        inbox.record(record(AlertKind.ALERT, "WB-2", 0, 10));
        inbox.record(record(AlertKind.REMINDER, "WB-3", 0, 10_000));

        assertThat(inbox.all()).hasSize(3);
        assertThat(inbox.count(AlertKind.ALERT)).isEqualTo(2);
        assertThat(inbox.count(AlertKind.REMINDER)).isEqualTo(1);
        assertThat(inbox.byKind(AlertKind.REMINDER))
                .singleElement()
                .extracting(ReceivedAlert::waybillNo)
                .isEqualTo("WB-3");
    }

    @Test
    @DisplayName("延迟时长按 born/consumed 之差计算")
    void shouldComputeDeliveryDelay() {
        inbox.record(record(AlertKind.REMINDER, "WB-3", 1_700_000_000_000L, 1_700_000_010_500L));

        assertThat(inbox.byKind(AlertKind.REMINDER).get(0).deliveryDelayMillis()).isEqualTo(10_500L);
    }

    @Test
    @DisplayName("all 返回快照，外部修改不影响收件箱")
    void shouldReturnSnapshot() {
        inbox.record(record(AlertKind.ALERT, "WB-1", 0, 10));

        assertThat(inbox.all()).isNotEmpty();
        assertThat(inbox.all().get(0)).isNotNull();
        // List.copyOf 的返回值不可变
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        inbox.all().add(record(AlertKind.ALERT, "WB-9", 0, 10)))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("clear 清空全部记录")
    void shouldClear() {
        inbox.record(record(AlertKind.ALERT, "WB-1", 0, 10));

        inbox.clear();

        assertThat(inbox.all()).isEmpty();
        assertThat(inbox.count(AlertKind.ALERT)).isZero();
    }

    /**
     * 同一条消息重投时 msgId 不变。
     *
     * <p>告警消费失败返回 {@code RECONSUME_LATER}，broker 会重投；这里如果照着追加，
     * 一条真实故障会在收件箱里出现两次，按条数告警的规则会把它算成第二次故障。</p>
     */
    @Test
    @DisplayName("同一 msgId 只记一次，第二次返回 false 且计数不变")
    void shouldIgnoreRedeliveredMsgId() {
        ReceivedAlert alert = record(AlertKind.ALERT, "WB-1", 0, 10);

        assertThat(inbox.record(alert)).isTrue();
        assertThat(inbox.record(alert)).isFalse();

        assertThat(inbox.all()).hasSize(1);
        assertThat(inbox.count(AlertKind.ALERT)).isEqualTo(1);
    }

    @Test
    @DisplayName("不同 msgId 的同运单告警照常各记一条（重复提交是业务问题，不该被吞）")
    void shouldKeepDifferentMsgIdsOfSameWaybill() {
        inbox.record(new ReceivedAlert(AlertKind.ALERT, "WB-1", "EXCEPTION @郑州", "MSG-A", 0, 10));
        inbox.record(new ReceivedAlert(AlertKind.ALERT, "WB-1", "EXCEPTION @郑州", "MSG-B", 0, 10));

        assertThat(inbox.all()).hasSize(2);
    }

    @Test
    @DisplayName("clear 之后同一 msgId 可以重新记录（重置语义要完整）")
    void shouldForgetMsgIdsOnClear() {
        ReceivedAlert alert = record(AlertKind.ALERT, "WB-1", 0, 10);
        inbox.record(alert);

        inbox.clear();

        assertThat(inbox.record(alert)).isTrue();
        assertThat(inbox.all()).hasSize(1);
    }
}
