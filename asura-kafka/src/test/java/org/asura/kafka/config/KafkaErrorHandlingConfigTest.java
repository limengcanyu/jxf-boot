package org.asura.kafka.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;

import java.util.List;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.RetryListener;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.backoff.FixedBackOff;

/**
 * 消费失败策略。
 *
 * <p>这些配置全是"配错了也不报错、只是消息静默丢失"的类型：没有 recoverer 就是打日志跳过，
 * 忘了 {@code setCommitRecovered} 就是重启后无限重放同一条毒消息。所以逐项断言，
 * 而不是只断言"拿到一个非 null 的 CommonErrorHandler"。</p>
 */
class KafkaErrorHandlingConfigTest {

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<Object, Object> kafkaTemplate = mock(KafkaTemplate.class);

    private final CommonErrorHandler handler =
            new KafkaErrorHandlingConfig().kafkaErrorHandler(kafkaTemplate);

    @Test
    @DisplayName("产出的是带死信转投的 DefaultErrorHandler")
    void buildsErrorHandlerWithDeadLetterRecoverer() {
        assertThat(handler).isInstanceOf(DefaultErrorHandler.class);

        Object tracker = ReflectionTestUtils.getField(handler, "failureTracker");
        Object recoverer = ReflectionTestUtils.getField(tracker, "recoverer");

        assertThat(recoverer).isInstanceOf(DeadLetterPublishingRecoverer.class);
    }

    @Test
    @DisplayName("退避策略：间隔 500ms、最多重试 2 次")
    void retriesWithFixedBackOff() {
        Object tracker = ReflectionTestUtils.getField(handler, "failureTracker");
        Object backOff = ReflectionTestUtils.getField(tracker, "backOff");

        assertThat(backOff).isInstanceOf(FixedBackOff.class);
        FixedBackOff fixed = (FixedBackOff) backOff;
        assertThat(fixed.getInterval()).isEqualTo(500L);
        assertThat(fixed.getMaxAttempts()).isEqualTo(2L);
    }

    @Test
    @DisplayName("转投死信后提交位移，且 IllegalArgumentException 不重试")
    void commitsRecoveredAndSkipsRetryForIllegalArgument() {
        assertThat(ReflectionTestUtils.getField(handler, "commitRecovered")).isEqualTo(true);

        // addNotRetryableExceptions 登记成「可重试 = false」，取回来应是 FALSE
        assertThat(((DefaultErrorHandler) handler).removeClassification(IllegalArgumentException.class))
                .isEqualTo(false);
        // 没登记过的异常保持默认（无分类），说明不是把所有异常都一棍子打成不重试
        assertThat(((DefaultErrorHandler) handler)
                .removeClassification(java.util.concurrent.TimeoutException.class)).isNull();
    }

    @Test
    @DisplayName("重试监听器会打出 topic/分区/位移与失败次数，且不因异常参数炸掉")
    void retryListenerLogsFailureContext() {
        Object tracker = ReflectionTestUtils.getField(handler, "failureTracker");
        @SuppressWarnings("unchecked")
        List<RetryListener> listeners = (List<RetryListener>) ReflectionTestUtils.getField(tracker, "retryListeners");

        assertThat(listeners).hasSize(1);
        ConsumerRecord<String, String> record = new ConsumerRecord<>(KafkaTopic.ORDER_EVENTS, 2, 42L, "order-1", "{}");

        assertThatCode(() -> listeners.getFirst()
                .failedDelivery(record, new RuntimeException("boom"), 2))
                .doesNotThrowAnyException();
    }
}