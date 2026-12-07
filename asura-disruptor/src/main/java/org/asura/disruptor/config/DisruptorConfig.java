package org.asura.disruptor.config;

import com.lmax.disruptor.RingBuffer;
import com.lmax.disruptor.WaitStrategy;
import com.lmax.disruptor.BlockingWaitStrategy;
import com.lmax.disruptor.SleepingWaitStrategy;
import com.lmax.disruptor.YieldingWaitStrategy;
import com.lmax.disruptor.dsl.Disruptor;
import com.lmax.disruptor.dsl.ProducerType;
import lombok.extern.slf4j.Slf4j;
import org.asura.disruptor.event.MessageEvent;
import org.asura.disruptor.event.MessageEventFactory;
import org.asura.disruptor.handler.LoggingExceptionHandler;
import org.asura.disruptor.handler.MessageEventHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Disruptor 装配。
 *
 * 两个关键点：
 * 1. 必须交给 Spring 管理生命周期（destroyMethod = shutdown），否则消费线程不会停，应用关不掉；
 * 2. Spring MVC 是多线程写入，ProducerType 必须是 MULTI。用 SINGLE 会破坏序号，出现丢消息或错乱。
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
public class DisruptorConfig {

    @Bean(destroyMethod = "shutdown")
    public Disruptor<MessageEvent> messageDisruptor(MessageEventHandler handler, DisruptorProperties properties) {
        int bufferSize = properties.getBufferSize();
        if (bufferSize < 2 || Integer.bitCount(bufferSize) != 1) {
            throw new IllegalStateException("asura.disruptor.buffer-size 必须是 2 的幂，当前=" + bufferSize);
        }

        AtomicInteger counter = new AtomicInteger();
        ThreadFactory threadFactory = runnable -> new Thread(runnable, "asura-disruptor-" + counter.incrementAndGet());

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
