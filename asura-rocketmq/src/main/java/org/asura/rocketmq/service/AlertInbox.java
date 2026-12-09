package org.asura.rocketmq.service;

import java.util.List;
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

    public void record(ReceivedAlert alert) {
        alerts.add(alert);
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
    }
}
