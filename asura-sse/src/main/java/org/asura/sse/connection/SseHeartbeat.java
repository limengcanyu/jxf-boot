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

    /**
     * 心跳线程与 {@link #stop()} 之间的闸门。
     * <p>
     * 光靠 {@code scheduler.shutdownNow()} 不够：中断只是"请求"，已经在跑的那一轮 {@code beat()} 照样会把
     * {@code broadcaster.heartbeat()} 和计数做完，于是 {@code stop()} 返回之后 {@code count()} 还会自己加 1
     * （4.6.318 在发版闸门里实测到：断言"stop 后 count 不变"偶发 expected 1 但实际 2）。
     * 现在 stop() 先拿锁把 {@code running} 置 false，再关调度器：要么某一轮在我拿到锁之前已经结束，
     * 要么它看到 {@code running == false} 直接返回，两种情况都不会在 stop() 返回后再写一次。
     */
    private final Object gate = new Object();

    private boolean running = true;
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
        if (interval <= 0) {
            // scheduleAtFixedRate 对非正周期直接抛 IllegalArgumentException，那会让整个应用起不来。
            // 配置写错（比如 sse.heartbeat-interval=0s）该是一条明确的告警，而不是一条看不懂的启动栈。
            log.warn("心跳间隔为 {}（非正数），不调度心跳；中间层会按空闲超时掐断长连接，请检查 sse.heartbeat-interval",
                    properties.heartbeatInterval());
            return;
        }
        scheduler.scheduleAtFixedRate(this::beat, interval, interval, TimeUnit.MILLISECONDS);
        log.info("SSE 心跳已启动，间隔 {}ms", interval);
    }

    /** 包内可见只是为了能在测试里手工触发一轮，验证 {@link #stop()} 之后的闸门确实生效。 */
    void beat() {
        synchronized (gate) {
            if (!running) {
                return;
            }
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
    }

    public long count() {
        return heartbeats.get();
    }

    @jakarta.annotation.PreDestroy
    public void stop() {
        // 先关闸门再关调度器：顺序反了的话，在飞的那一轮仍可能在 stop() 返回后补写一次心跳
        synchronized (gate) {
            running = false;
        }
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