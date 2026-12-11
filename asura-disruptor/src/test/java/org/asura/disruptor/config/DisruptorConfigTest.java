package org.asura.disruptor.config;

import com.lmax.disruptor.dsl.Disruptor;
import org.asura.disruptor.event.MessageEvent;
import org.asura.disruptor.handler.MessageEventHandler;
import org.asura.disruptor.handler.MessageProcessor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 环大小的校验。
 *
 * <p>这条校验值得测，因为配错的表现很隐蔽：Disruptor 用 {@code sequence & (size - 1)} 取下标，
 * 非 2 的幂不会报错，只会让事件落到错的槽位，表现为"偶发丢消息"——排查成本极高。
 * 与其等运行期偶发，不如启动就失败。
 */
class DisruptorConfigTest {

    @Test
    @DisplayName("非 2 的幂直接拒绝启动")
    void nonPowerOfTwoIsRejected() {
        assertThatThrownBy(() -> new DisruptorConfig().messageDisruptor(handler(), properties(1000)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("必须是 2 的幂")
                .hasMessageContaining("1000");
    }

    @Test
    @DisplayName("0 和 1 也拒绝，2 是最小可用的环")
    void tooSmallIsRejected() {
        assertThatThrownBy(() -> new DisruptorConfig().messageDisruptor(handler(), properties(0)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new DisruptorConfig().messageDisruptor(handler(), properties(1)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("合法的 2 的幂能装配出对应大小的环")
    void powerOfTwoIsAccepted() {
        Disruptor<MessageEvent> disruptor = new DisruptorConfig()
                .messageDisruptor(handler(), properties(64));
        try {
            assertThat(disruptor.getRingBuffer().getBufferSize()).isEqualTo(64);
        } finally {
            disruptor.shutdown();
        }
    }

    private MessageEventHandler handler() {
        return new MessageEventHandler(new MessageProcessor());
    }

    private DisruptorProperties properties(int bufferSize) {
        DisruptorProperties properties = new DisruptorProperties();
        properties.setBufferSize(bufferSize);
        properties.setWaitStrategy(DisruptorProperties.WaitStrategyType.SLEEPING);
        return properties;
    }
}