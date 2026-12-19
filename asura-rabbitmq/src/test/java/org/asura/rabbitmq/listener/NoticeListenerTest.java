package org.asura.rabbitmq.listener;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * fanout 广播的接收方：同一份通知在邮件、推送两个队列各来一次，互不影响。
 */
class NoticeListenerTest {

    private final NoticeListener listener = new NoticeListener();

    @Test
    @DisplayName("两个监听器各记一份，前缀区分来源")
    void bothListenersRecordIndependently() {
        listener.onMailNotice("订单已发货");
        listener.onPushNotice("订单已发货");

        assertThat(listener.received()).containsExactly("mail:订单已发货", "push:订单已发货");
    }

    @Test
    @DisplayName("received 返回不可变副本，外部改不动内部状态")
    void receivedIsImmutableCopy() {
        listener.onMailNotice("hi");

        List<String> snapshot = listener.received();

        assertThatThrownBy(() -> snapshot.add("tamper")).isInstanceOf(UnsupportedOperationException.class);
        assertThat(listener.received()).containsExactly("mail:hi");
    }

    @Test
    @DisplayName("clear 清空，测试之间互不串数据")
    void clearResetsState() {
        listener.onMailNotice("a");
        listener.onPushNotice("b");

        listener.clear();

        assertThat(listener.received()).isEmpty();
    }
}