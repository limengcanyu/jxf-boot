package org.asura.sse.connection;

import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 一条活跃的 SSE 连接。
 * <p>
 * {@code channels} 用并发集合：广播线程读、订阅请求写，两边同时发生是常态。
 * {@code emitter} 本身是线程安全的发送通道，但"发送失败即注销"必须由调用方保证。
 */
public record ClientConnection(String sessionId,
                               String clientId,
                               Set<String> channels,
                               SseEmitter emitter,
                               Instant connectedAt) {

    public static ClientConnection open(String sessionId, String clientId, String channel, SseEmitter emitter) {
        Set<String> channels = ConcurrentHashMap.newKeySet();
        if (channel != null && !channel.isBlank()) {
            channels.add(channel);
        }
        return new ClientConnection(sessionId, clientId, channels, emitter, Instant.now());
    }

    /**
     * 是否该收到这条频道的事件：不指定频道视为全局广播，谁都收；指定了就必须订阅过。
     */
    public boolean subscribedTo(String channel) {
        return channel == null || channel.isBlank() || channels.contains(channel);
    }
}