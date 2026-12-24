package org.asura.disruptor.config;

import com.lmax.disruptor.BlockingWaitStrategy;
import com.lmax.disruptor.SleepingWaitStrategy;
import com.lmax.disruptor.WaitStrategy;
import com.lmax.disruptor.YieldingWaitStrategy;
import com.lmax.disruptor.dsl.Disruptor;
import org.asura.disruptor.event.MessageEvent;
import org.asura.disruptor.handler.MessageEventHandler;
import org.asura.disruptor.handler.MessageProcessor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Method;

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
    @DisplayName("2 是最小合法环：把 <2 写成 <=2 会让最小可用配置启动失败")
    void smallestBufferSizeIsAccepted() {
        Disruptor<MessageEvent> disruptor = new DisruptorConfig().messageDisruptor(handler(), properties(2));
        try {
            assertThat(disruptor.getRingBuffer().getBufferSize()).isEqualTo(2);
        } finally {
            disruptor.shutdown();
        }
    }

    @Test
    @DisplayName("必须挂上默认异常处理器：少了它，消费端抛异常时线程静默退出，环还在收消息但再没人消费")
    void defaultExceptionHandlerIsInstalled() {
        Disruptor<MessageEvent> disruptor = new DisruptorConfig().messageDisruptor(handler(), properties(16));
        try {
            // Disruptor 4.x 没有 getter 读它，只能读字段；setDefaultExceptionHandler 塞进去的实例
            // 会被包进 ExceptionHandlerWrapper 的 delegate。删掉那行后 start() 会把 delegate 换成
            // FatalExceptionHandler（抛异常就停掉消费线程），所以必须往里看一眼而不是只判非 null。
            Object wrapper = ReflectionTestUtils.getField(disruptor, "exceptionHandler");
            assertThat(ReflectionTestUtils.getField(wrapper, "delegate"))
                    .isInstanceOf(org.asura.disruptor.handler.LoggingExceptionHandler.class);
        } finally {
            disruptor.shutdown();
        }
    }

    @Test
    @DisplayName("messageRingBuffer 交给容器的是同一个环，不是新造一个（新造的那个没接消费者）")
    void messageRingBufferExposesRunningRingBuffer() {
        Disruptor<MessageEvent> disruptor = new DisruptorConfig().messageDisruptor(handler(), properties(16));
        try {
            assertThat(new DisruptorConfig().messageRingBuffer(disruptor))
                    .isSameAs(disruptor.getRingBuffer());
        } finally {
            disruptor.shutdown();
        }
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

    @Test
    @DisplayName("三种等待策略都映射到对应的 WaitStrategy 实现")
    void waitStrategyIsMapped() {
        // Disruptor 4.0 没有公开 getWaitStrategy()，只能直接问这个私有方法。
        // 值得测：waitStrategy() 写漏一个 case 会编译不过，但写成 case BLOCKING -> new YieldingWaitStrategy()
        // 同样编译得过，而表现只是 CPU 占用/延迟不对——用起来完全正常，没法发现。
        assertThat(strategyOf(DisruptorProperties.WaitStrategyType.BLOCKING))
                .isInstanceOf(BlockingWaitStrategy.class);
        assertThat(strategyOf(DisruptorProperties.WaitStrategyType.SLEEPING))
                .isInstanceOf(SleepingWaitStrategy.class);
        assertThat(strategyOf(DisruptorProperties.WaitStrategyType.YIELDING))
                .isInstanceOf(YieldingWaitStrategy.class);
    }

    @Test
    @DisplayName("每个等待策略都能真的把环跑起来并消费掉消息")
    void everyWaitStrategyCanRun() throws InterruptedException {
        for (DisruptorProperties.WaitStrategyType type : DisruptorProperties.WaitStrategyType.values()) {
            DisruptorProperties properties = properties(8);
            properties.setWaitStrategy(type);
            MessageProcessor processor = new MessageProcessor();
            Disruptor<MessageEvent> disruptor = new DisruptorConfig()
                    .messageDisruptor(new MessageEventHandler(processor), properties);
            try {
                disruptor.getRingBuffer().publishEvent((event, sequence) -> event.setType("order"));
                long deadline = System.currentTimeMillis() + 3_000;
                while (processor.processedCount() == 0 && System.currentTimeMillis() < deadline) {
                    Thread.sleep(5);
                }
                assertThat(processor.processedCount()).as("%s 没消费到消息", type).isEqualTo(1);
            } finally {
                disruptor.shutdown();
            }
        }
    }

    @Test
    @DisplayName("消费线程名带 asura-disruptor 前缀，方便线程转储里认出来")
    void consumerThreadIsNamed() throws InterruptedException {
        Disruptor<MessageEvent> disruptor = new DisruptorConfig()
                .messageDisruptor(handler(), properties(8));
        try {
            Thread.sleep(200);
            assertThat(Thread.getAllStackTraces().keySet())
                    .map(Thread::getName)
                    .anyMatch(name -> name.startsWith("asura-disruptor-"));
        } finally {
            disruptor.shutdown();
        }
    }

    private WaitStrategy strategyOf(DisruptorProperties.WaitStrategyType type) {
        try {
            Method method = DisruptorConfig.class
                    .getDeclaredMethod("waitStrategy", DisruptorProperties.WaitStrategyType.class);
            method.setAccessible(true);
            return (WaitStrategy) method.invoke(new DisruptorConfig(), type);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("调用 DisruptorConfig.waitStrategy 失败", e);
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