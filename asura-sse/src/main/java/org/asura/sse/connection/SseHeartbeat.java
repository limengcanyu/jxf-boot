package org.asura.sse.connection;

import org.asura.sse.config.SseProperties;
import org.asura.sse.service.SseBroadcaster;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 心跳。
 * <p>
 * 没有心跳的 SSE 连接在中间层看起来就是"空闲 TCP"：Nginx 的 {@code proxy_read_timeout} 默认 60 秒，
 * 到点直接掐掉，而服务端还认为自己有几十个活跃连接。表现是"用户十分钟后收不到消息，刷新才好"。
 * <p>
 * 用单线程调度器：一次心跳就是遍历所有连接写一行注释，不需要并发。
 */
@Component
public class SseHeartbeat {

    private static final Logger log = LoggerFactory.getLogger(SseHeartbeat.class);

    private final SseBroadcaster broadcaster;
    private final SseProperties properties;
    private final AtomicLong heartbeats = new AtomicLong();
    private final ScheduledExecutorService scheduler =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "sse-heartbeat");
                thread.setDaemon(true);
                return thread;
            });

    public SseHeartbeat(SseBroadcaster broadcaster, SseProperties properties) {
        this.broadcaster = broadcaster;
        this.properties = properties;
    }

    @jakarta.annotation.PostConstruct
    public void start() {
        long interval = properties.heartbeatInterval().toMillis();
        scheduler.scheduleAtFixedRate(this::beat, interval, interval, TimeUnit.MILLISECONDS);
        log.info("SSE 心跳已启动，间隔 {}ms", interval);
    }

    private void beat() {
        try {
            int alive = broadcaster.heartbeat();
            heartbeats.incrementAndGet();
            if (alive > 0) {
                log.debug("心跳完成，存活连接 {}", alive);
            }
        } catch (RuntimeException ex) {
            // 心跳线程里抛异常会让 scheduleAtFixedRate 静默停止后续执行，必须自己兜住
            log.warn("心跳执行异常，本次跳过", ex);
        }
    }

    public long count() {
        return heartbeats.get();
    }

    @jakarta.annotation.PreDestroy
    public void stop() {
        scheduler.shutdownNow();
    }

    /**
     * 容器关闭时停掉心跳。@PreDestroy 已覆盖，这里额外监听是为了在测试场景下更早停止。
     */
    @EventListener(ContextClosedEvent.class)
    public void onShutdown() {
        stop();
    }
}