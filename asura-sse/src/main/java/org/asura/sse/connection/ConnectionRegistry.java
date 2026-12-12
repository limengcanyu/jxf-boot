package org.asura.sse.connection;

import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 连接注册表。
 * <p>
 * SSE 是"服务端记得每个连接"的模型，这张表就是全部状态。两个必须做到的点：
 * <ul>
 *   <li>注销只能发生一次：onCompletion / onTimeout / onError / 发送失败都会触发注销，
 *       并发注销同一个 session 不能抛异常；</li>
 *   <li>按频道过滤要在遍历时容忍并发修改（用 {@link ConcurrentHashMap} 的弱一致迭代）。</li>
 * </ul>
 */
@Component
public class ConnectionRegistry {

    private final Map<String, ClientConnection> sessions = new ConcurrentHashMap<>();

    public void add(ClientConnection connection) {
        sessions.put(connection.sessionId(), connection);
    }

    public Optional<ClientConnection> bySessionId(String sessionId) {
        return Optional.ofNullable(sessions.get(sessionId));
    }

    /**
     * 注销。返回被移除的连接，没有则返回 null——重复注销是正常场景（超时后浏览器重连、
     * 发送失败与 onError 同时触发），不该当作错误。
     */
    public ClientConnection remove(String sessionId) {
        return sessions.remove(sessionId);
    }

    public Collection<ClientConnection> all() {
        return List.copyOf(sessions.values());
    }

    public List<ClientConnection> byChannel(String channel) {
        return sessions.values().stream().filter(connection -> connection.subscribedTo(channel)).toList();
    }

    public List<ClientConnection> byClientId(String clientId) {
        return sessions.values().stream().filter(connection -> connection.clientId().equals(clientId)).toList();
    }

    public int size() {
        return sessions.size();
    }

    public long channelCount() {
        return sessions.values().stream().flatMap(connection -> connection.channels().stream()).distinct().count();
    }

    public void clear() {
        sessions.clear();
    }
}