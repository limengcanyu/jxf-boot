package org.asura.netty.controller;

import org.asura.netty.client.NettyClientConnection;
import org.asura.netty.dto.SendResult;
import org.asura.netty.exception.NettyTransportException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 接口回答的是"服务端回了什么"，所以失败必须变成非 2xx。
 *
 * <p>三种失败对应三个状态码，别把它们合并成 500——运维看日志时 504 指向"路由没接住"、
 * 502 指向"连接/对端崩了"，混在一起就分不清是配置问题还是网络问题。
 */
@DisplayName("NettyClientController：回包与失败码")
class NettyClientControllerTest {

    private final NettyClientConnection connection = mock(NettyClientConnection.class);

    private final NettyClientController controller = new NettyClientController(connection);

    @AfterEach
    void clearInterruptFlag() {
        Thread.interrupted();
    }

    @Test
    @DisplayName("临时连接接口把服务端回包原样返回，请求体带默认 age=21")
    void temporaryReturnsReply() throws Exception {
        when(connection.sendTemporary(anyString())).thenReturn("{\"name\":\"张三\",\"address\":\"上海市宝山区\"}");

        SendResult result = controller.sendTemporary("张三");

        assertThat(result.mode()).isEqualTo("temporary");
        assertThat(result.name()).isEqualTo("张三");
        assertThat(result.reply()).contains("上海市宝山区");
        verify(connection).sendTemporary("{\"name\":\"张三\",\"age\":21,\"address\":null}");
    }

    @Test
    @DisplayName("长连接接口走 sendPersistent，mode 标成 persistent")
    void persistentUsesLongConnection() throws Exception {
        when(connection.sendPersistent(anyString())).thenReturn("{}");

        SendResult result = controller.sendPersistent("赵四");

        assertThat(result.mode()).isEqualTo("persistent");
        assertThat(result.name()).isEqualTo("赵四");
        verify(connection).sendPersistent("{\"name\":\"赵四\",\"age\":21,\"address\":null}");
    }

    @Test
    @DisplayName("3 秒没回包 → 504，并提示去查路由")
    void timeoutBecomesGatewayTimeout() throws Exception {
        when(connection.sendPersistent(anyString())).thenThrow(new TimeoutException("3 秒没回"));

        assertThatThrownBy(() -> controller.sendPersistent("张三"))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.GATEWAY_TIMEOUT);
                    assertThat(e.getReason()).contains("3 秒内没有回包");
                });
    }

    @Test
    @DisplayName("被打断 → 503，并且把中断标记还给线程")
    void interruptBecomesServiceUnavailable() throws Exception {
        when(connection.sendTemporary(anyString())).thenThrow(new InterruptedException("stop"));

        assertThatThrownBy(() -> controller.sendTemporary("张三"))
                .isInstanceOfSatisfying(ResponseStatusException.class, e ->
                        assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));

        assertThat(Thread.currentThread().isInterrupted()).as("中断标记必须保留给上层").isTrue();
    }

    @Test
    @DisplayName("连接断 → 502，原因是根因而不是包装异常的类名")
    void executionFailureBecomesBadGateway() throws Exception {
        when(connection.sendTemporary(anyString()))
                .thenThrow(new ExecutionException(new IllegalStateException("服务端已关闭连接，未收到回包")));

        assertThatThrownBy(() -> controller.sendTemporary("张三"))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(e.getReason()).contains("发送失败：").contains("服务端已关闭连接");
                });
    }

    @Test
    @DisplayName("传输异常没有根因时，502 的原因回落到异常自己的 message")
    void transportFailureWithoutCauseUsesOwnMessage() throws Exception {
        when(connection.sendTemporary(anyString()))
                .thenThrow(new NettyTransportException("连不上 127.0.0.1:8023", null));

        assertThatThrownBy(() -> controller.sendTemporary("张三"))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(e.getReason()).isEqualTo("发送失败：连不上 127.0.0.1:8023");
                });
    }

}