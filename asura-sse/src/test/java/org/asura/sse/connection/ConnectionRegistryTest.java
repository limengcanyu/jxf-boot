package org.asura.sse.connection;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 连接注册表的纯单元测试：频道过滤错一位，用户就会收到别人的订单通知。
 */
class ConnectionRegistryTest {

    private ClientConnection connection(String sessionId, String clientId, String channel) {
        return ClientConnection.open(sessionId, clientId, channel, new SseEmitter());
    }

    @Test
    @DisplayName("注册后能按 sessionId 取到，注销后取不到且重复注销不报错")
    void addAndRemoveAreIdempotent() {
        ConnectionRegistry registry = new ConnectionRegistry();
        registry.add(connection("s1", "c1", "orders"));

        assertThat(registry.bySessionId("s1")).isPresent();
        assertThat(registry.size()).isEqualTo(1);

        assertThat(registry.remove("s1")).isNotNull();
        assertThat(registry.bySessionId("s1")).isEmpty();
        assertThat(registry.remove("s1")).as("重复注销是正常场景").isNull();
    }

    @Test
    @DisplayName("按频道过滤：只发给订阅了该频道的连接，未订阅的不受打扰")
    void channelFilterIsExact() {
        ConnectionRegistry registry = new ConnectionRegistry();
        registry.add(connection("s1", "c1", "orders"));
        registry.add(connection("s2", "c2", "alerts"));
        registry.add(connection("s3", "c3", null));

        assertThat(registry.byChannel("orders")).extracting(ClientConnection::sessionId).containsExactly("s1");
        assertThat(registry.byChannel("alerts")).extracting(ClientConnection::sessionId).containsExactly("s2");
        // null / 空频道视为全局广播：所有连接都收
        assertThat(registry.byChannel(null)).hasSize(3);
        assertThat(registry.byChannel("  ")).hasSize(3);
    }

    @Test
    @DisplayName("一个 client 可开多条连接（多标签页），按 clientId 能全部找到")
    void multipleConnectionsPerClient() {
        ConnectionRegistry registry = new ConnectionRegistry();
        registry.add(connection("s1", "c1", "orders"));
        registry.add(connection("s2", "c1", "orders"));
        registry.add(connection("s3", "c2", "orders"));

        assertThat(registry.byClientId("c1")).hasSize(2);
        assertThat(registry.byClientId("c2")).hasSize(1);
        assertThat(registry.channelCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("all() 是快照：要么在遍历前拷好，要么改到一半就 ConcurrentModificationException")
    void allReturnsSnapshot() {
        ConnectionRegistry registry = new ConnectionRegistry();
        registry.add(connection("s1", "c1", "orders"));
        registry.add(connection("s2", "c2", "alerts"));

        var snapshot = registry.all();
        assertThat(snapshot).extracting(ClientConnection::sessionId).containsExactlyInAnyOrder("s1", "s2");

        registry.add(connection("s3", "c3", "orders"));
        assertThat(snapshot).as("快照不随后续注册变化").hasSize(2);
    }

    @Test
    @DisplayName("clear() 清空全部连接（测试隔离与运维重置都用它）")
    void clearRemovesEverything() {
        ConnectionRegistry registry = new ConnectionRegistry();
        registry.add(connection("s1", "c1", "orders"));
        registry.add(connection("s2", "c2", "alerts"));

        registry.clear();

        assertThat(registry.size()).isZero();
        assertThat(registry.all()).isEmpty();
        assertThat(registry.channelCount()).isZero();
        assertThat(registry.byClientId("c1")).isEmpty();
    }
}