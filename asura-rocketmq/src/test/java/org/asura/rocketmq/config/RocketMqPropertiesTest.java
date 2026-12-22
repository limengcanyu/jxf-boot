package org.asura.rocketmq.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 配置在启动期校验：延迟级别写错会让每条提醒消息都被 broker 拒绝，
 * 与其等到运行期发现，不如让应用起不来。
 */
class RocketMqPropertiesTest {

    private static RocketMqProperties properties(String namesrv, int delayLevel) {
        return new RocketMqProperties(namesrv, "producer", "topic", "trace-group", "alert-group", 3000, delayLevel);
    }

    @Test
    @DisplayName("默认值可以直接构造出可用配置")
    void shouldAcceptDefaultShape() {
        RocketMqProperties properties = properties("127.0.0.1:9876", 3);

        assertThat(properties.namesrvAddr()).isEqualTo("127.0.0.1:9876");
        assertThat(properties.reminderDelayLevel()).isEqualTo(3);
        assertThat(properties.sendTimeoutMillis()).isEqualTo(3000);
    }

    @Test
    @DisplayName("namesrv 为空被拒绝")
    void shouldRejectBlankNamesrv() {
        assertThatThrownBy(() -> properties(" ", 3))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("namesrv-addr 不能为空");
    }

    @Test
    @DisplayName("延迟级别小于 1 被拒绝")
    void shouldRejectTooSmallDelayLevel() {
        assertThatThrownBy(() -> properties("127.0.0.1:9876", 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("1~18");
    }

    @Test
    @DisplayName("延迟级别大于 18 被拒绝")
    void shouldRejectTooLargeDelayLevel() {
        assertThatThrownBy(() -> properties("127.0.0.1:9876", 19))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("1~18");
    }

    @Test
    @DisplayName("发送超时非正数被拒绝")
    void shouldRejectNonPositiveTimeout() {
        assertThatThrownBy(() -> new RocketMqProperties("127.0.0.1:9876", "p", "t", "g1", "g2", 0, 3))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("send-timeout-millis");
    }

    @Test
    @DisplayName("消费组为空被拒绝")
    void shouldRejectBlankConsumerGroup() {
        assertThatThrownBy(() -> new RocketMqProperties("127.0.0.1:9876", "p", "t", " ", "g2", 3000, 3))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("trace-consumer-group");
    }

    @Test
    @DisplayName("延迟级别越界被拒绝：0 与 19 都要拦（broker 只认 1~18）")
    void shouldRejectDelayLevelOutOfRange() {
        assertThatThrownBy(() -> new RocketMqProperties("127.0.0.1:9876", "p", "t", "g1", "g2", 3000, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("reminder-delay-level");
        assertThatThrownBy(() -> new RocketMqProperties("127.0.0.1:9876", "p", "t", "g1", "g2", 3000, 19))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("reminder-delay-level");
    }

    @Test
    @DisplayName("配置项为 null 也被拒绝（绑定不到值时不等于合法）")
    void shouldRejectNullText() {
        assertThatThrownBy(() -> new RocketMqProperties("127.0.0.1:9876", "p", "t", null, "g2", 3000, 3))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("trace-consumer-group");
    }
}
