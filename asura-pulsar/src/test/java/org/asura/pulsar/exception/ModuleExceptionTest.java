package org.asura.pulsar.exception;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 三个异常各自的语义差别，全在消息文案里。
 *
 * <p>这层没有状态、没有分支，唯一的交付物就是"日志里能看出该不该重试"：
 * 不可重试的要说清哪个订单的哪个事件、为什么；可重试的不能把内网地址写进对外文案。
 */
@DisplayName("模块异常")
class ModuleExceptionTest {

    @Test
    @DisplayName("订单不存在：消息里带订单号，并说明事件可能还在队列里")
    void orderNotFound() {
        OrderNotFoundException exception = new OrderNotFoundException("A1");

        assertThat(exception).isInstanceOf(RuntimeException.class);
        assertThat(exception.getMessage()).contains("A1").contains("队列");
    }

    @Test
    @DisplayName("发布失败：保留原始 cause，排障时能顺到 broker 异常")
    void publishExceptionKeepsCause() {
        IllegalStateException cause = new IllegalStateException("broker 断连");
        OrderPublishException exception = new OrderPublishException("发布失败", cause);

        assertThat(exception.getCause()).isSameAs(cause);
        assertThat(exception.getMessage()).isEqualTo("发布失败");
    }

    @Test
    @DisplayName("事件被拒：单参构造用于业务校验失败，双参构造用于包住底层异常")
    void rejectedExceptionBothConstructors() {
        OrderEventRejectedException plain = new OrderEventRejectedException("金额必须为正数");
        IllegalArgumentException cause = new IllegalArgumentException("bad json");
        OrderEventRejectedException wrapped = new OrderEventRejectedException("消息体无法解析", cause);

        assertThat(plain.getCause()).isNull();
        assertThat(plain.getMessage()).isEqualTo("金额必须为正数");
        assertThat(wrapped.getCause()).isSameAs(cause);
        assertThat(wrapped.getMessage()).isEqualTo("消息体无法解析");
    }

    @Test
    @DisplayName("三个异常都是 RuntimeException：不能强制调用方 catch，否则就是变相吞异常")
    void allAreUnchecked() {
        assertThat(RuntimeException.class).isAssignableFrom(OrderEventRejectedException.class);
        assertThat(RuntimeException.class).isAssignableFrom(OrderNotFoundException.class);
        assertThat(RuntimeException.class).isAssignableFrom(OrderPublishException.class);
    }
}