package org.asura.rocketmq.service;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.asura.rocketmq.domain.AlertKind;
import org.asura.rocketmq.domain.ReceivedAlert;
import org.springframework.stereotype.Service;

/**
 * 告警收件箱。
 *
 * <p>用 {@link CopyOnWriteArrayList} 而不是加锁：写入频率是「有异常才写」，
 * 读取频率是「每次查列表」，典型的读多写少。</p>
 */
@Service
public class AlertInbox {

    private final List<ReceivedAlert> alerts = new CopyOnWriteArrayList<>();
    /**
     * 已经记过的 msgId。
     *
     * <p>告警消费失败时返回 {@code RECONSUME_LATER}，broker 会按退避表重投同一条消息——
     * <b>msgId 不变</b>。不判重的话运维会在收件箱里看到两条一模一样的告警，一条真实故障被记成两条，
     * 而"按条数告警"的规则又会把这次重投算成第二次故障。</p>
     */
    private final Set<String> seenMsgIds = ConcurrentHashMap.newKeySet();

    /**
     * 记一条告警。
     *
     * @return {@code true} 记下了；{@code false} 同一个 msgId 已经记过（重投），本次忽略
     */
    public boolean record(ReceivedAlert alert) {
        if (!seenMsgIds.add(alert.msgId())) {
            return false;
        }
        alerts.add(alert);
        return true;
    }

    public List<ReceivedAlert> all() {
        return List.copyOf(alerts);
    }

    public List<ReceivedAlert> byKind(AlertKind kind) {
        return alerts.stream().filter(alert -> alert.kind() == kind).toList();
    }

    public int count(AlertKind kind) {
        return (int) alerts.stream().filter(alert -> alert.kind() == kind).count();
    }

    public void clear() {
        alerts.clear();
        seenMsgIds.clear();
    }
}
