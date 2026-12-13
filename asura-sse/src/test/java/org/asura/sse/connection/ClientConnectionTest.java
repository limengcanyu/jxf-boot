package org.asura.sse.connection;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 单条连接。{@code subscribedTo} 是"该不该收到这条事件"的唯一判据，错一位就串频道。
 */
class ClientConnectionTest {

    private final SseEmitter emitter = new SseEmitter();

    @Test
    @DisplayName("带频道打开：频道已订阅，时间戳落上")
    void openWithChannelSubscribes() {
        ClientConnection connection = ClientConnection.open("s1", "c1", "orders", emitter);

        assertThat(connection.sessionId()).isEqualTo("s1");
        assertThat(connection.clientId()).isEqualTo("c1");
        assertThat(connection.emitter()).isSameAs(emitter);
        assertThat(connection.channels()).containsExactly("orders");
        assertThat(connection.connectedAt()).isNotNull();
    }

    @Test
    @DisplayName("频道为 null 或空白时不写入集合，避免出现空频道名")
    void openWithoutChannelLeavesChannelsEmpty() {
        assertThat(ClientConnection.open("s1", "c1", null, emitter).channels()).isEmpty();
        assertThat(ClientConnection.open("s2", "c2", "  ", emitter).channels()).isEmpty();
    }

    @Test
    @DisplayName("事件不带频道（全局）谁都收；带频道就必须订阅过")
    void subscribedToMatchesExactChannel() {
        ClientConnection connection = ClientConnection.open("s1", "c1", "orders", emitter);

        assertThat(connection.subscribedTo(null)).as("全局广播").isTrue();
        assertThat(connection.subscribedTo("  ")).as("空白等同全局").isTrue();
        assertThat(connection.subscribedTo("orders")).isTrue();
        assertThat(connection.subscribedTo("alerts")).isFalse();
        assertThat(connection.subscribedTo("Orders")).as("区分大小写").isFalse();
    }

    @Test
    @DisplayName("channels 是并发集合：广播线程遍历时订阅线程可安全增删")
    void channelsAreConcurrentSafe() throws Exception {
        ClientConnection connection = ClientConnection.open("s1", "c1", "orders", emitter);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            pool.submit(() -> {
                await(start);
                for (int i = 0; i < 200; i++) {
                    connection.channels().add("c" + i);
                }
            });
            pool.submit(() -> {
                await(start);
                for (int i = 0; i < 200; i++) {
                    connection.subscribedTo("orders");
                    connection.channels().remove("c" + i);
                }
            });
            start.countDown();
            pool.shutdown();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        } finally {
            pool.shutdownNow();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }
}