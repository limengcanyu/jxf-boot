package org.asura.rocketmq.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.common.ServiceState;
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
            // 超时刻意取一个不等于 DefaultMQProducer 默认值（3000）的数：
            // 用 3000 的话，就算 setSendMsgTimeout 被删掉，getter 读到的还是 3000，断言形同虚设
            "127.0.0.1:9876", "producer-g", "trace-topic", "trace-cg", "alert-cg", 4321, 3);

    private final RocketMqConfig config = new RocketMqConfig();

    @Test
    @DisplayName("生产者：group / namesrv / 超时都来自配置，发送失败重试 2 次")
    void producerBean() throws Exception {
        DefaultMQProducer producer = config.parcelProducer(PROPERTIES);
        try {
            assertThat(producer.getProducerGroup()).isEqualTo("producer-g");
            assertThat(producer.getNamesrvAddr()).isEqualTo("127.0.0.1:9876");
            assertThat(producer.getSendMsgTimeout()).isEqualTo(4321);
            assertThat(producer.getRetryTimesWhenSendFailed()).isEqualTo(2);
            // 起没起过是两回事：只断言参数的话，删掉 start() 测试照样绿，
            // 而没启动的生产者第一次 send 就会抛「服务未启动」
            assertThat(producer.getDefaultMQProducerImpl().getServiceState())
                    .isEqualTo(ServiceState.RUNNING);
        } finally {
            producer.shutdown();
        }
    }

    /**
     * 装配参数与调用顺序用 mock 钉住，不连任何东西。
     *
     * <p>原来的写法是让真的 {@code DefaultMQPushConsumer} 去连 127.0.0.1:9876 并断言"必须抛异常"——
     * 那等于把"本机有没有跑 RocketMQ"写进了测试：开发机开着 broker 时 {@code start()} 正常返回，
     * 这两条就红，而 CI 里没 broker 时又是绿的。同一个仓库两种结果，比没有测试更糟。</p>
     */
    @Test
    @DisplayName("轨迹消费者：group / namesrv / 订阅 TRACE / 顺序监听，装配完就 start")
    void traceConsumerWiring() throws Exception {
        DefaultMQPushConsumer consumer = mock(DefaultMQPushConsumer.class);
        RocketMqConfig withMock = new RocketMqConfig() {
            @Override
            DefaultMQPushConsumer createConsumer(String group) {
                assertThat(group).isEqualTo("trace-cg");
                return consumer;
            }
        };
        ParcelTraceListener listener = mock(ParcelTraceListener.class);

        assertThat(withMock.parcelTraceConsumer(PROPERTIES, listener)).isSameAs(consumer);

        verify(consumer).setNamesrvAddr("127.0.0.1:9876");
        verify(consumer).subscribe("trace-topic", MessageTags.TRACE_SUBSCRIPTION);
        verify(consumer).registerMessageListener(listener);
        verify(consumer).start();
    }

    @Test
    @DisplayName("告警消费者：独立消费组、独立订阅表达式（ALERT || REMINDER）")
    void alertConsumerWiring() throws Exception {
        DefaultMQPushConsumer consumer = mock(DefaultMQPushConsumer.class);
        RocketMqConfig withMock = new RocketMqConfig() {
            @Override
            DefaultMQPushConsumer createConsumer(String group) {
                assertThat(group).isEqualTo("alert-cg");
                return consumer;
            }
        };
        ParcelAlertListener listener = mock(ParcelAlertListener.class);

        assertThat(withMock.parcelAlertConsumer(PROPERTIES, listener)).isSameAs(consumer);

        verify(consumer).setNamesrvAddr("127.0.0.1:9876");
        verify(consumer).subscribe("trace-topic", MessageTags.ALERT_SUBSCRIPTION);
        verify(consumer).registerMessageListener(listener);
        verify(consumer).start();
    }

    @Test
    @DisplayName("默认工厂返回的是真消费者：抽工厂不能把生产路径改成返回 null")
    void defaultFactoryCreatesRealConsumer() {
        DefaultMQPushConsumer consumer = new RocketMqConfig().createConsumer("cg-x");

        assertThat(consumer).isNotNull();
        assertThat(consumer.getConsumerGroup()).isEqualTo("cg-x");
    }
}
