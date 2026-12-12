package org.asura.rocketmq.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.stream.IntStream;
import org.apache.rocketmq.common.message.Message;
import org.apache.rocketmq.common.message.MessageQueue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 顺序消息能否成立全看这个选择器：同一运单必须每次落到同一个队列。
 */
class WaybillQueueSelectorTest {

    private static final List<MessageQueue> QUEUES = IntStream.range(0, 4)
            .mapToObj(queueId -> new MessageQueue("asura-parcel-trace", "broker-a", queueId))
            .toList();

    private static final Message MESSAGE = new Message("asura-parcel-trace", "TRACE", "WB-1", new byte[0]);

    @Test
    @DisplayName("同一运单始终选择同一个队列")
    void shouldAlwaysPickSameQueueForSameWaybill() {
        MessageQueue first = WaybillQueueSelector.INSTANCE.select(QUEUES, MESSAGE, "WB-20261209-001");
        MessageQueue second = WaybillQueueSelector.INSTANCE.select(QUEUES, MESSAGE, "WB-20261209-001");

        assertThat(first).isEqualTo(second);
    }

    @Test
    @DisplayName("负数 hashCode 也落在合法下标内")
    void shouldHandleNegativeHashCode() {
        // "polygenelubricants".hashCode() 是负数，正好可以验证 floorMod
        assertThat("polygenelubricants".hashCode()).isNegative();

        MessageQueue queue = WaybillQueueSelector.INSTANCE.select(QUEUES, MESSAGE, "polygenelubricants");

        assertThat(QUEUES).contains(queue);
    }

    @Test
    @DisplayName("不同运单会分散到多个队列，而不是全压在一个队列上")
    void shouldSpreadWaybillsAcrossQueues() {
        List<Integer> usedQueueIds = IntStream.range(0, 200)
                .mapToObj(index -> WaybillQueueSelector.INSTANCE
                        .select(QUEUES, MESSAGE, "WB-" + index).getQueueId())
                .distinct()
                .toList();

        assertThat(usedQueueIds).hasSizeGreaterThan(1);
    }

    @Test
    @DisplayName("broker 没有返回队列时明确失败，而不是空指针")
    void shouldRejectEmptyQueueList() {
        assertThatThrownBy(() -> WaybillQueueSelector.INSTANCE.select(List.of(), MESSAGE, "WB-1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("没有返回任何队列");
    }

    @Test
    @DisplayName("null 队列列表同样明确失败")
    void shouldRejectNullQueueList() {
        assertThatThrownBy(() -> WaybillQueueSelector.INSTANCE.select(null, MESSAGE, "WB-1"))
                .isInstanceOf(IllegalStateException.class);
    }
}
