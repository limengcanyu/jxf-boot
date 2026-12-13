package org.asura.kafka.exception;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 投递失败的异常：必须能把"是消息写入失败"和"底层原因"两件事都带出去，
 * 上层才能区分"回滚本地事务"和"记日志重发"。
 */
class OrderEventPublishExceptionTest {

    @Test
    @DisplayName("单参构造：只有消息")
    void messageOnly() {
        OrderEventPublishException e = new OrderEventPublishException("写入失败");

        assertThat(e.getMessage()).isEqualTo("写入失败");
        assertThat(e.getCause()).isNull();
    }

    @Test
    @DisplayName("双参构造：保留底层 cause（broker 异常/超时）")
    void messageAndCause() {
        RuntimeException cause = new RuntimeException("broker 不可用");
        OrderEventPublishException e = new OrderEventPublishException("写入失败", cause);

        assertThat(e.getMessage()).isEqualTo("写入失败");
        assertThat(e.getCause()).isSameAs(cause);
    }
}