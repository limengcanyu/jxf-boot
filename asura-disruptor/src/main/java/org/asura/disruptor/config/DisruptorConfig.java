package org.asura.disruptor.config;

import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

import com.lmax.disruptor.BlockingWaitStrategy;
import com.lmax.disruptor.RingBuffer;
import com.lmax.disruptor.SleepingWaitStrategy;
import com.lmax.disruptor.WaitStrategy;
import com.lmax.disruptor.YieldingWaitStrategy;
import com.lmax.disruptor.dsl.Disruptor;
import com.lmax.disruptor.dsl.ProducerType;
import lombok.extern.slf4j.Slf4j;
import org.asura.disruptor.event.MessageEvent;
import org.asura.disruptor.event.MessageEventFactory;
import org.asura.disruptor.handler.LoggingExceptionHandler;
import org.asura.disruptor.handler.MessageEventHandler;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Disruptor 装配。
 *
 * <p>两个关键点：
 * <ol>
 *   <li>必须交给 Spring 管理生命周期（{@code destroyMethod = shutdown}），否则消费线程不会停，应用关不掉；</li>
 *   <li>Spring MVC 是多线程写入，{@code ProducerType} 必须是 {@code MULTI}。
 *       用 {@code SINGLE} 会破坏序号，出现丢消息或错乱。</li>
 * </ol>
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(DisruptorProperties.class)
public class DisruptorConfig {

    @Bean(destroyMethod = "shutdown")
    public Disruptor<MessageEvent> messageDisruptor(MessageEventHandler handler, DisruptorProperties properties) {
        int bufferSize = properties.getBufferSize();
        // 环大小必须是 2 的幂：Disruptor 用 sequence & (size - 1) 取下标，非 2 的幂会算错位
        if (bufferSize < 2 || Integer.bitCount(bufferSize) != 1) {
            throw new IllegalStateException("asura.disruptor.buffer-size 必须是 2 的幂，当前=" + bufferSize);
        }

        AtomicInteger counter = new AtomicInteger();
        ThreadFactory threadFactory = runnable ->
                new Thread(runnable, "asura-disruptor-" + counter.incrementAndGet());

        Disruptor<MessageEvent> disruptor = new Disruptor<>(
                new MessageEventFactory(),
                bufferSize,
                threadFactory,
                ProducerType.MULTI,
                waitStrategy(properties.getWaitStrategy()));

        disruptor.setDefaultExceptionHandler(new LoggingExceptionHandler());
        disruptor.handleEventsWith(handler);
        disruptor.start();

        log.info("Disruptor 启动完成 bufferSize={} waitStrategy={}", bufferSize, properties.getWaitStrategy());
        return disruptor;
    }

    @Bean
    public RingBuffer<MessageEvent> messageRingBuffer(Disruptor<MessageEvent> disruptor) {
        return disruptor.getRingBuffer();
    }

    private WaitStrategy waitStrategy(DisruptorProperties.WaitStrategyType type) {
        return switch (type) {
            case BLOCKING -> new BlockingWaitStrategy();
            case YIELDING -> new YieldingWaitStrategy();
            case SLEEPING -> new SleepingWaitStrategy();
        };
    }
}