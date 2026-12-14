package org.asura.rocketmq.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.mock;

import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.asura.rocketmq.MessageTags;
import org.asura.rocketmq.listener.ParcelAlertListener;
import org.asura.rocketmq.listener.ParcelTraceListener;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 三个 bean 的装配参数：group、namesrv、超时、订阅表达式。
 *
 * <p>这里刻意不连真实 broker：{@code DefaultMQProducer/Consumer.start()} 只启动本地客户端实例
 * 与后台线程，路由是懒加载的，所以 namesrv 不可达也能起来——真正收发由 *IT 覆盖。
 * 每个用例结束都 {@code shutdown()}，否则后台线程会拖住 surefire。</p>
 */
@DisplayName("RocketMqConfig：客户端装配参数")
class RocketMqConfigTest {

    private static final RocketMqProperties PROPERTIES = new RocketMqProperties(
            "127.0.0.1:9876", "producer-g", "trace-topic", "trace-cg", "alert-cg", 3000, 3);

    private final RocketMqConfig config = new RocketMqConfig();

    @Test
    @DisplayName("生产者：group / namesrv / 超时都来自配置，发送失败重试 2 次")
    void producerBean() throws Exception {
        DefaultMQProducer producer = config.parcelProducer(PROPERTIES);
        try {
            assertThat(producer.getProducerGroup()).isEqualTo("producer-g");
            assertThat(producer.getNamesrvAddr()).isEqualTo("127.0.0.1:9876");
            assertThat(producer.getSendMsgTimeout()).isEqualTo(3000);
            assertThat(producer.getRetryTimesWhenSendFailed()).isEqualTo(2);
        } finally {
            producer.shutdown();
        }
    }

    @Test
    @DisplayName("轨迹消费者：namesrv 不可达就在启动期失败，而不是静默起一个永远收不到消息的消费者")
    void traceConsumerFailsFastWhenNamesrvUnreachable() {
        ParcelTraceListener listener = mock(ParcelTraceListener.class);

        Throwable thrown = catchThrowable(() -> config.parcelTraceConsumer(PROPERTIES, listener));

        assertThat(thrown).isNotNull();
        assertThat(causeMessages(thrown)).as("异常里要能看出连的是哪个 namesrv").contains("127.0.0.1:9876");
    }

    @Test
    @DisplayName("告警消费者：同样在 namesrv 不可达时快速失败，不会留下半启动的消费者")
    void alertConsumerFailsFastWhenNamesrvUnreachable() {
        ParcelAlertListener listener = mock(ParcelAlertListener.class);

        Throwable thrown = catchThrowable(() -> config.parcelAlertConsumer(PROPERTIES, listener));

        assertThat(thrown).isNotNull();
        assertThat(causeMessages(thrown)).contains("127.0.0.1:9876");
    }

    /** 把整条 cause 链的 message 拼起来：RocketMQ 常把根因包在中层异常里 */
    private static String causeMessages(Throwable thrown) {
        StringBuilder text = new StringBuilder();
        for (Throwable current = thrown; current != null; current = current.getCause()) {
            text.append(current).append('\n');
        }
        return text.toString();
    }

}