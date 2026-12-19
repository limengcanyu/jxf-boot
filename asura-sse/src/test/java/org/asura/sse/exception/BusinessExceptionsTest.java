package org.asura.sse.exception;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 业务异常：只承载消息，状态码由 web 层翻译（异常类自己不依赖 HTTP）。
 */
class BusinessExceptionsTest {

    @Test
    @DisplayName("订单不存在：消息里带上订单号，便于日志定位")
    void orderNotFoundCarriesOrderNo() {
        OrderNotFoundException ex = new OrderNotFoundException("ORD-7");

        assertThat(ex).isInstanceOf(RuntimeException.class);
        assertThat(ex.getMessage()).isEqualTo("订单不存在：ORD-7");
    }

    @Test
    @DisplayName("客户端不在线：消息里带上 clientId")
    void clientNotFoundCarriesClientId() {
        ClientNotFoundException ex = new ClientNotFoundException("page-42");

        assertThat(ex).isInstanceOf(RuntimeException.class);
        assertThat(ex.getMessage()).isEqualTo("没有活跃连接的客户端：page-42");
    }
}