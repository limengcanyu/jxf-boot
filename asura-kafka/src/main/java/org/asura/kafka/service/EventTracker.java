package org.asura.kafka.service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.asura.kafka.domain.OrderEvent;
import org.springframework.stereotype.Component;

/**
 * 内存记录"处理了哪些事件、哪些进了死信"，供接口查询与测试断言。
 *
 * <p>演示用，不参与业务判断：真实项目里处理结果要落库，没有这种内存表。</p>
 */
@Component
public class EventTracker {

    private final Map<String, OrderEvent> processed = new ConcurrentHashMap<>();
    private final List<DeadLetter> deadLetters = new CopyOnWriteArrayList<>();

    public void recordProcessed(OrderEvent event) {
        processed.put(event.orderId(), event);
    }

    /**
     * 记一条死信。
     *
     * <p>载荷按<b>原始报文</b>存，不存 {@link OrderEvent}：反序列化失败的那条路径里根本没有
     * 能构造出来的 {@code OrderEvent}，能拿到的只有字节。两条路径统一成"key + 原文 + 原因"，
     * 查询接口也不用分情况。</p>
     */
    public void recordDeadLetter(String key, String payload, String reason) {
        deadLetters.add(new DeadLetter(key, payload, reason));
    }

    public List<OrderEvent> processed() {
        return List.copyOf(processed.values());
    }

    public List<DeadLetter> deadLetters() {
        return List.copyOf(deadLetters);
    }

    public void clear() {
        processed.clear();
        deadLetters.clear();
    }

    /**
     * 一条死信。
     *
     * @param key     消息 key（正常路径就是 orderId）
     * @param payload 原始报文；反序列化失败时它是坏掉的那段字符串
     * @param reason  失败原因（多个异常串起来时只取最外层消息）
     */
    public record DeadLetter(String key, String payload, String reason) {

        /** 便于断言：约定 key 就是 orderId。 */
        public String orderId() {
            return key;
        }
    }
}
