package org.asura.rocketmq.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 轨迹是消息体的形状定义，构造期把非法数据拦下来，消费端就不必每条消息都重新怀疑字段。
 */
class ParcelTraceTest {

    private static ParcelTrace trace(int sequence, TraceStatus status) {
        return new ParcelTrace("WB-1", sequence, status, "南阳中转场", 1_700_000_000_000L);
    }

    @Test
    @DisplayName("合法轨迹能正常构造")
    void shouldBuildValidTrace() {
        ParcelTrace trace = trace(1, TraceStatus.PICKED_UP);

        assertThat(trace.waybillNo()).isEqualTo("WB-1");
        assertThat(trace.sequence()).isEqualTo(1);
        assertThat(trace.isTerminal()).isFalse();
        assertThat(trace.isAlerting()).isFalse();
    }

    @Test
    @DisplayName("运单号为空被拒绝")
    void shouldRejectBlankWaybillNo() {
        assertThatThrownBy(() -> new ParcelTrace(" ", 1, TraceStatus.PICKED_UP, "南阳", 1L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("运单号不能为空");
    }

    @Test
    @DisplayName("运单号超过 64 个字符被拒绝")
    void shouldRejectTooLongWaybillNo() {
        String longWaybill = "W".repeat(65);

        assertThatThrownBy(() -> new ParcelTrace(longWaybill, 1, TraceStatus.PICKED_UP, "南阳", 1L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("长度不能超过 64");
    }

    @Test
    @DisplayName("正好 64 个字符的运单号是合法的：上限写的是「不能超过 64」")
    void shouldAcceptWaybillNoAtLimit() {
        String atLimit = "W".repeat(64);

        assertThat(new ParcelTrace(atLimit, 1, TraceStatus.PICKED_UP, "南阳", 1L).waybillNo()).hasSize(64);
    }

    @Test
    @DisplayName("序号小于 1 被拒绝")
    void shouldRejectNonPositiveSequence() {
        assertThatThrownBy(() -> trace(0, TraceStatus.PICKED_UP))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("轨迹序号从 1 开始");
    }

    @Test
    @DisplayName("状态为空被拒绝")
    void shouldRejectNullStatus() {
        assertThatThrownBy(() -> trace(1, null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("地点为空被拒绝")
    void shouldRejectBlankLocation() {
        assertThatThrownBy(() -> new ParcelTrace("WB-1", 1, TraceStatus.PICKED_UP, "", 1L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("轨迹地点不能为空");
    }

    @Test
    @DisplayName("发生时间必须是正数毫秒戳")
    void shouldRejectNonPositiveTimestamp() {
        assertThatThrownBy(() -> new ParcelTrace("WB-1", 1, TraceStatus.PICKED_UP, "南阳", 0L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("正数毫秒戳");
    }

    @Test
    @DisplayName("DELIVERED 是终态，EXCEPTION 需要告警")
    void shouldClassifyTerminalAndAlerting() {
        assertThat(trace(5, TraceStatus.DELIVERED).isTerminal()).isTrue();
        assertThat(trace(5, TraceStatus.DELIVERED).isAlerting()).isFalse();
        assertThat(trace(6, TraceStatus.EXCEPTION).isAlerting()).isTrue();
        assertThat(trace(6, TraceStatus.EXCEPTION).isTerminal()).isFalse();
    }

    @Test
    @DisplayName("运单号与地点为 null 时也拒绝（不是只拦空白串）")
    void shouldRejectNullWaybillAndLocation() {
        assertThatThrownBy(() -> new ParcelTrace(null, 1, TraceStatus.PICKED_UP, "南阳", 1L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("运单号不能为空");
        assertThatThrownBy(() -> new ParcelTrace("WB-1", 1, TraceStatus.PICKED_UP, null, 1L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("轨迹地点不能为空");
    }

    @Test
    @DisplayName("终态判断收在枚举上：只有 DELIVERED 是终态")
    void terminalOnlyForDelivered() {
        assertThat(TraceStatus.DELIVERED.isTerminal()).isTrue();
        assertThat(TraceStatus.PICKED_UP.isTerminal()).isFalse();
        assertThat(TraceStatus.IN_TRANSIT.isTerminal()).isFalse();
        assertThat(TraceStatus.OUT_FOR_DELIVERY.isTerminal()).isFalse();
        assertThat(TraceStatus.EXCEPTION.isTerminal()).isFalse();
    }
}
