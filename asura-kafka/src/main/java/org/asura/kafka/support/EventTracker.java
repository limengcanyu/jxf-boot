package org.asura.kafka.support;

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

    public void recordDeadLetter(OrderEvent event, String reason) {
        deadLetters.add(new DeadLetter(event, reason));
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
     * @param event  原始事件
     * @param reason 失败原因（多个异常串起来时只取最外层消息）
     */
    public record DeadLetter(OrderEvent event, String reason) {
    }
}
