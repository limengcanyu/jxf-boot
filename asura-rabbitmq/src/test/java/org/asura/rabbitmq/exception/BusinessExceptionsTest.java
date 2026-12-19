package org.asura.rabbitmq.exception;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 业务异常：只带消息与 cause，状态码由 web 层翻译。
 */
class BusinessExceptionsTest {

    @Test
    @DisplayName("订单不存在带订单号")
    void orderNotFoundCarriesId() {
        OrderNotFoundException ex = new OrderNotFoundException("o-9");

        assertThat(ex).isInstanceOf(RuntimeException.class);
        assertThat(ex.getMessage()).isEqualTo("订单不存在: o-9");
    }

    @Test
    @DisplayName("消息退回带交换机与路由键——排查时这两个值是关键")
    void notRoutableCarriesRoutingInfo() {
        MessageNotRoutableException ex = new MessageNotRoutableException("ex-1", "rk-1");

        assertThat(ex.getMessage()).contains("ex-1").contains("rk-1");
    }

    @Test
    @DisplayName("发布异常保留原始 cause；也支持只给消息")
    void publishExceptionKeepsCause() {
        IllegalStateException cause = new IllegalStateException("channel closed");

        assertThat(new MessagePublishException("发送失败", cause))
                .hasMessage("发送失败")
                .hasCause(cause);
        assertThat(new MessagePublishException("超时")).hasMessage("超时").hasNoCause();
    }
}